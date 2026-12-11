package cloud.mistry.combo;

import org.slf4j.LoggerFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.output.Slf4jLogConsumer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;

/**
 * The Docker image under test, named by {@code -Dcombo.image}, for the tests that run it (DockerImageIT, and
 * CityPageIT in the browser-tests profile). Without the property those tests are skipped.
 */
final class ComboImage
{
    static final String IMAGE = System.getProperty("combo.image", "");

    /** The API and the probes (/livez, /readyz). */
    static final int SERVER_PORT = 8080;

    /** Actuator: /actuator/prometheus and /actuator/health. */
    static final int MANAGEMENT_PORT = 8081;

    private ComboImage()
    {
    }

    /**
     * Liveness is UP even without a dictionary, so it tells us the app has started either way.
     * The container's own log goes to the test output, prefixed with its name, for when a test fails.
     */
    static GenericContainer<?> container(String name)
    {
        return new GenericContainer<>(DockerImageName.parse(IMAGE))
                .withLogConsumer(new Slf4jLogConsumer(LoggerFactory.getLogger("container." + name)))
                .withExposedPorts(SERVER_PORT, MANAGEMENT_PORT)
                .waitingFor(Wait.forHttp("/livez").forPort(SERVER_PORT).forStatusCode(200))
                .withStartupTimeout(Duration.ofMinutes(2));
    }
}
