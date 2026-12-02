package cloud.mistry.combo;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.nio.file.Path;

@SpringBootApplication
public class ComboRunner
{
    public static void main(String[] args)
    {
        SpringApplication.run(ComboRunner.class, args);
    }

    /**
     * The one Combo the API uses. Set {@code combo.dictionary} to load a different word list.
     */
    @Bean
    Combo combo(@Value("${combo.dictionary:/usr/share/dict/words}") String dictionary)
    {
        return new Combo(Path.of(dictionary));
    }
}
