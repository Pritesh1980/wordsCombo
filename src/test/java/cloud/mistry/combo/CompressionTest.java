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

    @Test
    void notGzippedUnlessAsked() throws Exception
    {
        HttpResponse<String> response = get(port, "/combo/numbers");

        assertEquals(200, response.statusCode());
        assertEquals(Optional.empty(), response.headers().firstValue("Content-Encoding"));
    }
}
