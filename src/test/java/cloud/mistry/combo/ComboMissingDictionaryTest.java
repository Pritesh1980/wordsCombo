package cloud.mistry.combo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The app still starts without a dictionary, so the health check has to be what reports it.
 */
@WebMvcTest(controllers = ComboRestController.class, properties = "combo.dictionary=no-such-dictionary")
class ComboMissingDictionaryTest
{
    @Autowired
    private MockMvc mvc;

    @Test
    void healthCheckReports503WhenDictionaryMissing() throws Exception
    {
        mvc.perform(get("/combo"))
           .andExpect(status().isServiceUnavailable());
    }
}
