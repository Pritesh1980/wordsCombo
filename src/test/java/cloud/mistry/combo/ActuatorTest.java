package cloud.mistry.combo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The Actuator endpoints Kubernetes and Prometheus use, with the dictionary loaded.
 */
// See ComboRestControllerTest for why PIT needs a fresh context.
@DirtiesContext
@SpringBootTest(properties = "combo.dictionary=words")
@AutoConfigureMockMvc
class ActuatorTest
{
    @Autowired
    private MockMvc mvc;

    @Test
    void readinessIsUpWithDictionary() throws Exception
    {
        mvc.perform(get("/actuator/health/readiness"))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void livenessIsUp() throws Exception
    {
        mvc.perform(get("/actuator/health/liveness"))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void prometheusServesMetrics() throws Exception
    {
        mvc.perform(get("/actuator/prometheus"))
           .andExpect(status().isOk())
           .andExpect(content().string(containsString("jvm_memory_used_bytes")));
    }

    /**
     * Only health and prometheus are exposed. These leak configuration or memory (env, heapdump...),
     * or change behaviour (loggers accepts POST to set log levels, so DEBUG would log user input).
     */
    @ParameterizedTest
    @ValueSource(strings = {"env", "beans", "configprops", "mappings", "heapdump", "threaddump", "loggers", "metrics"})
    void otherEndpointsAreNotExposed(String endpoint) throws Exception
    {
        mvc.perform(get("/actuator/" + endpoint))
           .andExpect(status().isNotFound());
    }
}
