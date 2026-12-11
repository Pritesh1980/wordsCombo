package cloud.mistry.combo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The city page at / and the three.js it imports from the WebJar. Drawing it needs a browser, so that's
 * CityPageIT; this only checks the server side.
 */
// See ComboRestControllerTest for why PIT needs a fresh context.
@DirtiesContext
@WebMvcTest(controllers = ComboRestController.class, properties = "combo.dictionary=words")
class CityPageTest
{
    /** A URL with a scheme, or a protocol-relative one such as //cdn.example.com. */
    private static final Pattern OTHER_HOST = Pattern.compile("https?://|//cdn");

    @Autowired
    private MockMvc mvc;

    @Test
    void rootForwardsToThePage() throws Exception
    {
        mvc.perform(get("/"))
           .andExpect(status().isOk())
           .andExpect(forwardedUrl("index.html"));
    }

    @Test
    void pageImportsThreeFromTheWebJar() throws Exception
    {
        mvc.perform(get("/index.html"))
           .andExpect(status().isOk())
           .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
           .andExpect(content().string(containsString("\"three\": \"/webjars/three/build/three.module.js\"")))
           .andExpect(content().string(containsString("/city/main.js")));
    }

    /** webjars-locator-lite fills in the version, so the page doesn't change when Dependabot bumps three. */
    @Test
    void threeIsServedWithoutAVersionInThePath() throws Exception
    {
        mvc.perform(get("/webjars/three/build/three.module.js")).andExpect(status().isOk());
        mvc.perform(get("/webjars/three/examples/jsm/controls/MapControls.js")).andExpect(status().isOk());
    }

    /** The page must work with only the app reachable: no CDN, no fonts or scripts from anywhere else. */
    @Test
    void pageLoadsNothingFromOtherHosts() throws IOException
    {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        List<Resource> files = new ArrayList<>();
        files.add(resolver.getResource("classpath:static/index.html"));
        files.addAll(Arrays.asList(resolver.getResources("classpath:static/city/*.js")));

        assertTrue(files.stream().anyMatch(file -> "main.js".equals(file.getFilename())), "static/city/main.js not found");
        for( Resource file : files )
        {
            String text = file.getContentAsString(StandardCharsets.UTF_8);
            assertFalse(OTHER_HOST.matcher(text).find(), file.getFilename() + " refers to another host");
        }
    }
}
