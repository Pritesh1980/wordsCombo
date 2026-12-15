package cloud.mistry.combo.openapi;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Title, description and licence for the generated OpenAPI docs, served at /v3/api-docs with Swagger UI at
 * /swagger-ui.html. The licence is the one in the repo's LICENSE file.
 */
@Configuration
public class OpenApiConfig
{
    @Bean
    public OpenAPI wordsComboApi()
    {
        return new OpenAPI().info(new Info()
                .title("WordsCombo API")
                .description("6-letter words to 6-digit number patterns and back")
                .version("1.0.0")
                .license(new License().name("Apache 2.0").url("https://www.apache.org/licenses/LICENSE-2.0")));
    }
}
