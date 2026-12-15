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
 * Starts the whole application, not just the controller, so configuration that only the full
 * context loads (OpenAPI, logging, every auto-configuration) is checked too.
 */
// A fresh context for each test, so PIT credits the bean methods to both tests and runs the API docs
// check against changes to OpenApiConfig (see ComboRestControllerTest for why PIT needs this).
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@SpringBootTest(properties = "combo.dictionary=words")
@AutoConfigureMockMvc
class ComboApplicationTest
{
    @Autowired
    private MockMvc mvc;

    @Test
    void apiDocsDescribeTheLookupEndpoints() throws Exception
    {
        mvc.perform(get("/v3/api-docs"))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.info.title").value("WordsCombo API"))
           .andExpect(jsonPath("$.paths['/combo/words/{word}'].get").exists())
           .andExpect(jsonPath("$.paths['/combo/numbers/{number}'].get").exists())
           .andExpect(jsonPath("$.paths['/combo/numbers'].get").exists());
    }

    /** The docs name the licence in the repo's LICENSE file. */
    @Test
    void apiDocsGiveTheApacheLicence() throws Exception
    {
        mvc.perform(get("/v3/api-docs"))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.info.license.name").value("Apache 2.0"))
           .andExpect(jsonPath("$.info.license.url").value("https://www.apache.org/licenses/LICENSE-2.0"));
    }

    /** The endpoint returns bytes it made at startup; the docs still describe the JSON in them. */
    @Test
    void apiDocsDescribeAllNumbersAsJson() throws Exception
    {
        mvc.perform(get("/v3/api-docs"))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.paths['/combo/numbers'].get.responses['200'].content['application/json'].schema.type").value("object"))
           .andExpect(jsonPath("$.paths['/combo/numbers'].get.responses['200'].content['application/json'].schema.additionalProperties.items['$ref']")
                   .value("#/components/schemas/RankedWord"))
           .andExpect(jsonPath("$.paths['/combo/numbers'].get.parameters").doesNotExist());
    }

    @Test
    void apiDocsDescribeTheProblemDetailFor400() throws Exception
    {
        mvc.perform(get("/v3/api-docs"))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.paths['/combo/words/{word}'].get.responses['400'].content['application/problem+json']").exists())
           .andExpect(jsonPath("$.paths['/combo/numbers/{number}'].get.responses['400'].content['application/problem+json']").exists());
    }

    @Test
    void swaggerUiIsServed() throws Exception
    {
        mvc.perform(get("/swagger-ui.html"))
           .andExpect(status().is3xxRedirection());
    }
}
