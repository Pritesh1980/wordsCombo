package cloud.mistry.combo;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.lifecycle.Startables;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import static cloud.mistry.combo.ComboImage.IMAGE;
import static cloud.mistry.combo.ComboImage.MANAGEMENT_PORT;
import static cloud.mistry.combo.ComboImage.SERVER_PORT;
import static cloud.mistry.combo.ComboImage.container;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Runs the real Docker image and calls it over HTTP, as a deployment would. This checks what only the
 * image can get wrong: the bundled dictionary, the user it runs as, its labels, the probes (/livez and
 * /readyz on 8080), the metrics on the management port (8081) only, how browsers revalidate the page (the
 * jar's file dates), and the log format.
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
    private static final HttpClient HTTP = HttpClient.newHttpClient();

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

    /**
     * The running app and the image's labels agree on which build this is: /actuator/info's commit is the
     * revision label (CI passes both from one build argument). A release image's version label is the app's
     * version; any other image has no version label and runs a snapshot.
     */
    @Test
    void infoAgreesWithTheImageLabels() throws Exception
    {
        HttpResponse<String> response = get(combo, MANAGEMENT_PORT, "/actuator/info");
        assertEquals(200, response.statusCode());
        JsonNode build = JsonMapper.builder().build().readTree(response.body()).path("build");
        Map<String, String> labels = combo.getContainerInfo().getConfig().getLabels();
        assertEquals(labels.get("org.opencontainers.image.revision"), build.path("commit").asString());
        String version = build.path("version").asString();
        String versionLabel = labels.get("org.opencontainers.image.version");
        if( versionLabel == null ) assertTrue(version.endsWith("-SNAPSHOT"), "unlabelled image runs " + version);
        else assertEquals(versionLabel, version);
    }

    /** Scanners and registries read the licence from this label (an SPDX id). */
    @Test
    void imageNamesItsLicence()
    {
        assertEquals("Apache-2.0",
                combo.getContainerInfo().getConfig().getLabels().get("org.opencontainers.image.licenses"));
    }

    /**
     * The jar dates every file 1980-02-01, so a browser holding a copy from any release asks "changed since
     * 1980?". Answering by date would always say no, and the browser would keep the old page after a deploy.
     */
    @Test
    void pageIsSentAgainToABrowserHoldingAnOldCopy() throws Exception
    {
        for( String path : List.of("/", "/city/main.js", "/webjars/three/build/three.module.js") )
        {
            URI uri = URI.create("http://" + combo.getHost() + ":" + combo.getMappedPort(SERVER_PORT) + path);
            HttpResponse<String> response = HTTP.send(
                    HttpRequest.newBuilder(uri).header("If-Modified-Since", "Fri, 01 Feb 1980 00:00:00 GMT").build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, response.statusCode(), path);
            assertEquals("no-cache", response.headers().firstValue("Cache-Control").orElse(""), path);
            assertTrue(response.headers().firstValue("ETag").isPresent(), path + " has no ETag");
        }
    }

    /** Every log line starts with its level, so tools that read the log line by line can parse each one. */
    @Test
    void logLinesStartWithTheirLevel()
    {
        assertEquals(List.of(), combo.getLogs().lines().filter(line -> line.startsWith(" [")).toList());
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
