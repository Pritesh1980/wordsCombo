package cloud.mistry.combo;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;

import java.net.http.HttpResponse;
import java.util.Optional;

import static cloud.mistry.combo.LocalHttp.get;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * GET /combo/numbers is 651 KB of JSON, about 139 KB gzipped, so the server compresses responses for clients
 * that ask. Compression happens in Tomcat, which MockMvc skips, so these call a real port.
 */
// See ComboRestControllerTest for why PIT needs a fresh context.
@DirtiesContext
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
                properties = {"combo.dictionary=words", LocalHttp.SERVER_ON_LOOPBACK, LocalHttp.MANAGEMENT_ON_LOOPBACK})
class CompressionTest
{
    @LocalServerPort
    private int port;

    @Test
    void allNumbersIsGzippedWhenAsked() throws Exception
    {
        HttpResponse<String> response = get(port, "/combo/numbers", "Accept-Encoding", "gzip");

        assertEquals(200, response.statusCode());
        assertEquals(Optional.of("gzip"), response.headers().firstValue("Content-Encoding"));
    }

    /** Tomcat only compresses responses of 2 KB or more, so lookups go out exactly as before. */
    @Test
    void lookupsAreNotGzipped() throws Exception
    {
        HttpResponse<String> response = get(port, "/combo/words/HAMMER", "Accept-Encoding", "gzip");

        assertEquals(200, response.statusCode());
        assertEquals(Optional.empty(), response.headers().firstValue("Content-Encoding"));
    }

    /** A browser checking its gzipped copy gets a 304: the ETag survives compression. */
    @Test
    void gzippedAllNumbersRevalidates() throws Exception
    {
        String etag = get(port, "/combo/numbers", "Accept-Encoding", "gzip").headers().firstValue("ETag").orElseThrow();

        HttpResponse<String> again = get(port, "/combo/numbers", "Accept-Encoding", "gzip", "If-None-Match", etag);

        assertEquals(304, again.statusCode());
    }

    /**
     * three.core.js is 1.47 MB, or 292 KB gzipped. Tomcat won't compress a response with a strong ETag, so
     * static files must keep a weak one (StaticFiles).
     */
    @Test
    void staticFilesAreGzippedWhenAsked() throws Exception
    {
        HttpResponse<String> response = get(port, "/webjars/three/build/three.core.js", "Accept-Encoding", "gzip");

        assertEquals(200, response.statusCode());
        assertEquals(Optional.of("gzip"), response.headers().firstValue("Content-Encoding"));
    }

    /** A browser checking its gzipped copy of the page gets a 304, as for GET /combo/numbers. */
    @Test
    void gzippedStaticFileRevalidates() throws Exception
    {
        String etag = get(port, "/city/main.js", "Accept-Encoding", "gzip").headers().firstValue("ETag").orElseThrow();

        HttpResponse<String> again = get(port, "/city/main.js", "Accept-Encoding", "gzip", "If-None-Match", etag);

        assertEquals(304, again.statusCode());
    }

    @Test
    void notGzippedUnlessAsked() throws Exception
    {
        HttpResponse<String> response = get(port, "/combo/numbers");

        assertEquals(200, response.statusCode());
        assertEquals(Optional.empty(), response.headers().firstValue("Content-Encoding"));
    }
}
