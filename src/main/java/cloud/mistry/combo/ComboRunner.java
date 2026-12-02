package cloud.mistry.combo;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import software.amazon.awssdk.regions.Region;
import software.amazon.codeguruprofilerjavaagent.Profiler;

import java.nio.file.Paths;

@SpringBootApplication
public class ComboRunner
{
    public static void main(String[] args)
    {
        startProfiler(ProfilerSettings.from(System.getenv()));
        SpringApplication.run(ComboRunner.class, args);
    }

    /**
     * Starts AWS CodeGuru Profiler unless AWS_CODEGURU_PROFILER_ENABLED=false (see {@link ProfilerSettings}).
     * The region goes to the profiler only, rather than through the JVM-wide aws.region property.
     */
    private static void startProfiler(ProfilerSettings settings)
    {
        if( !settings.enabled() )
        {
            return;
        }

        Profiler.builder()
                .profilingGroupName(settings.profilingGroup())
                .awsRegionToReportTo(Region.of(settings.region()))
                .build()
                .start();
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
