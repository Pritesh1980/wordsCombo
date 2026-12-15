package cloud.mistry.combo.openapi;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Title and description for the generated OpenAPI docs, served at /v3/api-docs with Swagger UI at /swagger-ui.html.
 * No licence: the repo doesn't have one, so the docs mustn't grant one.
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
                .version("1.0.0"));
    }
}
