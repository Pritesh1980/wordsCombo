package cloud.mistry.combo;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;

import java.net.http.HttpResponse;

import static cloud.mistry.combo.LocalHttp.get;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Without a dictionary the pod should stop getting traffic (readiness DOWN) but not be restarted
 * (liveness UP), because a restart won't make the dictionary appear. See ActuatorTest for the ports.
 */
// See ComboRestControllerTest for why PIT needs a fresh context.
@DirtiesContext
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
                properties = {"combo.dictionary=no-such-dictionary", LocalHttp.SERVER_ON_LOOPBACK, LocalHttp.MANAGEMENT_ON_LOOPBACK})
class ActuatorMissingDictionaryTest
{
    @LocalServerPort
    private int serverPort;

    @LocalManagementPort
    private int managementPort;

    @Test
    void readinessIsDownWithoutDictionary() throws Exception
    {
        HttpResponse<String> response = get(serverPort, "/readyz");
        assertEquals(503, response.statusCode());
        assertEquals("{\"status\":\"DOWN\"}", response.body());
    }

    @Test
    void livenessStaysUpWithoutDictionary() throws Exception
    {
        HttpResponse<String> response = get(serverPort, "/livez");
        assertEquals(200, response.statusCode());
        assertEquals("{\"status\":\"UP\"}", response.body());
    }

    /** The root health includes every indicator, so it is DOWN too: don't point a liveness or load-balancer check at it. */
    @Test
    void rootHealthIsDownWithoutDictionary() throws Exception
    {
        HttpResponse<String> response = get(managementPort, "/actuator/health");
        assertEquals(503, response.statusCode());
        assertTrue(response.body().contains("\"status\":\"DOWN\""), response.body());
    }
}
