package cloud.mistry.combo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * How browsers cache the city page and three.js. The jar dates every file 1980-02-01, so Last-Modified can't
 * say a file changed: a browser asking "changed since 1980?" was always told no and kept the old page after a
 * deploy. Static files are revalidated on every use instead, against an ETag taken from their content.
 * <p>
 * The whole application, because the ETags come from configuration that a controller slice doesn't load.
 * DockerImageIT checks the same against the jar in the image, where the 1980 dates are.
 */
// See ComboRestControllerTest for why PIT needs a fresh context.
@DirtiesContext
@SpringBootTest(properties = "combo.dictionary=words")
@AutoConfigureMockMvc
class StaticFilesTest
{
    private static final String MAIN_JS = "/city/main.js";

    @Autowired
    private MockMvc mvc;

    private String eTagOf(String path) throws Exception
    {
        String eTag = mvc.perform(get(path)).andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        assertNotNull(eTag, path + " has no ETag");
        return eTag;
    }

    @Test
    void staticFilesAreRevalidatedOnEveryUse() throws Exception
    {
        mvc.perform(get(MAIN_JS))
           .andExpect(status().isOk())
           .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache"))
           .andExpect(header().exists(HttpHeaders.ETAG))
           .andExpect(header().doesNotExist(HttpHeaders.LAST_MODIFIED));
    }

    @Test
    void unchangedStaticFileIsNotSentAgain() throws Exception
    {
        mvc.perform(get(MAIN_JS).header(HttpHeaders.IF_NONE_MATCH, eTagOf(MAIN_JS)))
           .andExpect(status().isNotModified());
    }

    /** What a browser holding an older release's copy sends. */
    @Test
    void changedStaticFileIsSentAgain() throws Exception
    {
        mvc.perform(get(MAIN_JS).header(HttpHeaders.IF_NONE_MATCH, "\"an-older-release\""))
           .andExpect(status().isOk())
           .andExpect(header().exists(HttpHeaders.ETAG));
    }

    @Test
    void eachFileHasItsOwnETag() throws Exception
    {
        assertNotEquals(eTagOf(MAIN_JS), eTagOf("/city/scene.js"));
    }

    /** Dependabot bumps three without changing its URL, so browsers have to revalidate it too. */
    @Test
    void threeFromTheWebJarIsRevalidatedToo() throws Exception
    {
        mvc.perform(get("/webjars/three/build/three.module.js"))
           .andExpect(status().isOk())
           .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache"))
           .andExpect(header().exists(HttpHeaders.ETAG))
           .andExpect(header().doesNotExist(HttpHeaders.LAST_MODIFIED));
    }

    /**
     * springdoc serves Swagger UI itself, out of reach of spring.web.resources.* and Boot's customizers. Its files
     * have no version in their URLs either, and a browser left to guess keeps a file from 1980 for years.
     */
    @Test
    void swaggerUiIsRevalidatedToo() throws Exception
    {
        mvc.perform(get("/swagger-ui/swagger-ui-bundle.js"))
           .andExpect(status().isOk())
           .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache"))
           .andExpect(header().exists(HttpHeaders.ETAG))
           .andExpect(header().doesNotExist(HttpHeaders.LAST_MODIFIED));
    }

    /** springdoc fills in this page per request and says not to store it, which is stricter and stays. */
    @Test
    void swaggerPageKeepsItsOwnCacheRule() throws Exception
    {
        mvc.perform(get("/swagger-ui/index.html"))
           .andExpect(status().isOk())
           .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
    }
}
