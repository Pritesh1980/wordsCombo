package cloud.mistry.combo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Without a dictionary the pod should stop getting traffic (readiness DOWN) but not be restarted
 * (liveness UP), because a restart won't make the dictionary appear.
 */
// See ComboRestControllerTest for why PIT needs a fresh context.
@DirtiesContext
@SpringBootTest(properties = "combo.dictionary=no-such-dictionary")
@AutoConfigureMockMvc
class ActuatorMissingDictionaryTest
{
    @Autowired
    private MockMvc mvc;

    @Test
    void readinessIsDownWithoutDictionary() throws Exception
    {
        mvc.perform(get("/actuator/health/readiness"))
           .andExpect(status().isServiceUnavailable())
           .andExpect(jsonPath("$.status").value("DOWN"));
    }

    /** The root health includes every indicator, so it is DOWN too: don't point a liveness or load-balancer check at it. */
    @Test
    void rootHealthIsDownWithoutDictionary() throws Exception
    {
        mvc.perform(get("/actuator/health"))
           .andExpect(status().isServiceUnavailable())
           .andExpect(jsonPath("$.status").value("DOWN"));
    }

    @Test
    void livenessStaysUpWithoutDictionary() throws Exception
    {
        mvc.perform(get("/actuator/health/liveness"))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.status").value("UP"));
    }
}
