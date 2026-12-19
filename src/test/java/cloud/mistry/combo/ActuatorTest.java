package cloud.mistry.combo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpResponse;

import static cloud.mistry.combo.LocalHttp.get;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The endpoints Kubernetes and Prometheus use, with the dictionary loaded. Actuator has its own
 * management port, so the API's port only has the probes (/livez, /readyz). MockMvc can't reach a
 * separate management server, so these call both random ports over HTTP.
 */
// See ComboRestControllerTest for why PIT needs a fresh context.
@DirtiesContext
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
                properties = {"combo.dictionary=words", LocalHttp.SERVER_ON_LOOPBACK, LocalHttp.MANAGEMENT_ON_LOOPBACK})
class ActuatorTest
{
    @LocalServerPort
    private int serverPort;

    @LocalManagementPort
    private int managementPort;

    @Test
    void actuatorHasItsOwnPort()
    {
        assertNotEquals(serverPort, managementPort);
    }

    @Test
    void readinessIsUpOnServerPort() throws Exception
    {
        HttpResponse<String> response = get(serverPort, "/readyz");
        assertEquals(200, response.statusCode());
        assertEquals("{\"status\":\"UP\"}", response.body());
    }

    @Test
    void livenessIsUpOnServerPort() throws Exception
    {
        HttpResponse<String> response = get(serverPort, "/livez");
        assertEquals(200, response.statusCode());
        assertEquals("{\"status\":\"UP\"}", response.body());
    }

    @Test
    void prometheusServesMetricsOnManagementPort() throws Exception
    {
        HttpResponse<String> response = get(managementPort, "/actuator/prometheus");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("jvm_memory_used_bytes"), "no JVM metrics in /actuator/prometheus");
    }

    @Test
    void healthGroupsStayOnManagementPort() throws Exception
    {
        assertEquals(200, get(managementPort, "/actuator/health/readiness").statusCode());
        assertEquals(200, get(managementPort, "/actuator/health/liveness").statusCode());
    }

    /**
     * Which build this is: the version (pom.xml's, or a release's from its v1.2.3 tag) and the commit, which CI
     * passes to the image build (whose Maven build runs these tests too). Built without one, it's "unknown".
     * DockerImageIT checks the image's commit is the one in its revision label.
     */
    @Test
    void infoSaysWhichBuildThisIs() throws Exception
    {
        HttpResponse<String> response = get(managementPort, "/actuator/info");
        assertEquals(200, response.statusCode());
        JsonNode build = JsonMapper.builder().build().readTree(response.body()).path("build");
        assertTrue(build.path("version").asString().matches("\\d+\\.\\d+(?:\\.\\d+)?(?:-[A-Za-z0-9.-]+)?"), "version: " + build.path("version"));
        assertTrue(build.path("commit").asString().matches("unknown|[0-9a-f]{40}"), "commit: " + build.path("commit"));
    }

    /** Whatever can reach the API (combo-service, a load balancer) can't read metrics, health details or build info. */
    @ParameterizedTest
    @ValueSource(strings = {"/actuator", "/actuator/prometheus", "/actuator/health", "/actuator/health/readiness",
                            "/actuator/info"})
    void actuatorIsNotOnServerPort(String path) throws Exception
    {
        assertEquals(404, get(serverPort, path).statusCode());
    }

    /**
     * Only health, prometheus and info are exposed. These leak configuration or memory (env, heapdump...),
     * or change behaviour (loggers accepts POST to set log levels, so DEBUG would log user input).
     */
    @ParameterizedTest
    @ValueSource(strings = {"env", "beans", "configprops", "mappings", "heapdump", "threaddump", "loggers", "metrics"})
    void otherEndpointsAreNotExposed(String endpoint) throws Exception
    {
        assertEquals(404, get(managementPort, "/actuator/" + endpoint).statusCode());
    }
}
