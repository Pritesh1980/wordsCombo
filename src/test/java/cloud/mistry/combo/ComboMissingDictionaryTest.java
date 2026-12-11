package cloud.mistry.combo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The app still starts without a dictionary, so the health check has to be what reports it.
 */
// Throw the Spring context away afterwards. Each test class needs its own context anyway, so this costs
// nothing normally, but PIT (mvn ... pitest-maven:mutationCoverage) runs many code changes in one JVM and
// would otherwise reuse a context built before the change, never seeing changes to bean methods.
@DirtiesContext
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

    /** Like a number lookup returning [], so the page can tell "no dictionary" from "request failed". */
    @Test
    void allNumbersIsEmptyWithoutDictionary() throws Exception
    {
        mvc.perform(get("/combo/numbers"))
           .andExpect(status().isOk())
           .andExpect(content().json("{}", JsonCompareMode.STRICT));
    }
}
