package cloud.mistry.combo;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.output.Slf4jLogConsumer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Runs the real Docker image and calls it over HTTP, as a deployment would. This checks what only the
 * image can get wrong: the bundled dictionary, the user it runs as, its labels, the probes (/livez and
 * /readyz on 8080), and the metrics on the management port (8081) only.
 * <p>
 * It tests a given image rather than building one, so CI tests the exact image it publishes. Locally:
 * <pre>
 *   docker build -t combo:local .
 *   mvn test-compile failsafe:integration-test failsafe:verify -Dcombo.image=combo:local
 * </pre>
 * Without {@code -Dcombo.image} it is skipped, so {@code mvn verify} doesn't need Docker.
 */
class DockerImageIT
{
    private static final String IMAGE = System.getProperty("combo.image", "");

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    /** The API and the probes (/livez, /readyz). */
    private static final int SERVER_PORT = 8080;

    /** Actuator: /actuator/prometheus and /actuator/health. */
    private static final int MANAGEMENT_PORT = 8081;

    /** As shipped: the dictionary bundled at /usr/share/dict/words. */
    private static GenericContainer<?> combo;

    /** Configured, through the environment, with a dictionary that doesn't exist. */
    private static GenericContainer<?> noDictionary;

    @BeforeAll
    static void startContainers()
    {
        assumeTrue(!IMAGE.isBlank(), "Set -Dcombo.image=<image> to test a Docker image");
        combo = container("combo");
        noDictionary = container("no-dictionary").withEnv("COMBO_DICTIONARY", "/nonexistent");
        Startables.deepStart(combo, noDictionary).join();
    }

    @AfterAll
    static void stopContainers()
    {
        if( combo != null ) combo.stop();
        if( noDictionary != null ) noDictionary.stop();
    }

    /**
     * Liveness is UP even without a dictionary, so it tells us the app has started either way.
     * The container's own log goes to the test output, prefixed with its name, for when a test fails.
     */
    private static GenericContainer<?> container(String name)
    {
        return new GenericContainer<>(DockerImageName.parse(IMAGE))
                .withLogConsumer(new Slf4jLogConsumer(LoggerFactory.getLogger("container." + name)))
                .withExposedPorts(SERVER_PORT, MANAGEMENT_PORT)
                .waitingFor(Wait.forHttp("/livez").forPort(SERVER_PORT).forStatusCode(200))
                .withStartupTimeout(Duration.ofMinutes(2));
    }

    private static HttpResponse<String> get(GenericContainer<?> container, int port, String path) throws IOException, InterruptedException
    {
        URI uri = URI.create("http://" + container.getHost() + ":" + container.getMappedPort(port) + path);
        return HTTP.send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void readinessIsUpWithBundledDictionary() throws Exception
    {
        HttpResponse<String> response = get(combo, SERVER_PORT, "/readyz");
        assertEquals(200, response.statusCode());
        assertEquals("{\"status\":\"UP\"}", response.body());
    }

    @Test
    void numberLookupUsesBundledDictionary() throws Exception
    {
        HttpResponse<String> response = get(combo, SERVER_PORT, "/combo/numbers/813358");
        assertEquals(200, response.statusCode());
        assertEquals("[\"HAMMER\",\"HUMMER\",\"RAMMER\",\"RUMMER\"]", response.body());
    }

    @Test
    void prometheusServesMetrics() throws Exception
    {
        HttpResponse<String> response = get(combo, MANAGEMENT_PORT, "/actuator/prometheus");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("jvm_memory_used_bytes"), "no JVM metrics in /actuator/prometheus");
    }

    /** Whatever can reach the API port can't read the metrics. */
    @Test
    void prometheusIsNotOnServerPort() throws Exception
    {
        assertEquals(404, get(combo, SERVER_PORT, "/actuator/prometheus").statusCode());
    }

    @Test
    void runsAsUnprivilegedUser() throws Exception
    {
        assertEquals("10001", combo.execInContainer("id", "-u").getStdout().trim());
    }

    /** The source label links the package published to ghcr.io to the repo. */
    @Test
    void imageLinksToSourceRepo()
    {
        assertEquals("https://github.com/Pritesh1980/wordsCombo",
                combo.getContainerInfo().getConfig().getLabels().get("org.opencontainers.image.source"));
    }

    @Test
    void readinessIsDownWithoutDictionary() throws Exception
    {
        HttpResponse<String> response = get(noDictionary, SERVER_PORT, "/readyz");
        assertEquals(503, response.statusCode());
        assertEquals("{\"status\":\"DOWN\"}", response.body());
    }

    @Test
    void livenessStaysUpWithoutDictionary() throws Exception
    {
        HttpResponse<String> response = get(noDictionary, SERVER_PORT, "/livez");
        assertEquals(200, response.statusCode());
        assertEquals("{\"status\":\"UP\"}", response.body());
    }
}
