package cloud.mistry.combo;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import software.amazon.codeguruprofilerjavaagent.Profiler;

import java.nio.file.Paths;

@SpringBootApplication
public class ComboRunner
{
    public static void main(String[] args)
    {
        // AWS CodeGuru profiler
        System.setProperty("aws.region", "eu-west-1");

        new Profiler.Builder()
                .profilingGroupName("WordsCombo-ProfilingGroup")
                .build()
                .start();

        SpringApplication.run(ComboRunner.class, args);

    }

    /**
     * The one Combo the API uses. Set {@code combo.dictionary} to load a different word list.
     */
    @Bean
    Combo combo(@Value("${combo.dictionary:/usr/share/dict/words}") String dictionary)
    {
        return new Combo(Paths.get(dictionary));
    }
}
