package cloud.mistry.combo;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProfilerSettingsTest
{
    private static Map<String, String> env(String... keysAndValues)
    {
        Map<String, String> env = new HashMap<>();
        for( int i=0; i<keysAndValues.length; i+=2 )
        {
            env.put(keysAndValues[i], keysAndValues[i+1]);
        }
        return env;
    }

    @Test
    void defaultsMatchTheExistingAwsSetup()
    {
        ProfilerSettings settings = ProfilerSettings.from(Collections.emptyMap());

        assertTrue(settings.enabled());
        assertEquals("WordsCombo-ProfilingGroup", settings.profilingGroup());
        assertEquals("eu-west-1", settings.region());
    }

    @Test
    void canBeTurnedOff()
    {
        assertFalse(ProfilerSettings.from(env("AWS_CODEGURU_PROFILER_ENABLED", "false")).enabled());
        assertFalse(ProfilerSettings.from(env("AWS_CODEGURU_PROFILER_ENABLED", "FALSE")).enabled());
    }

    @Test
    void profilingGroupComesFromEnvironment()
    {
        assertEquals("Other-Group", ProfilerSettings.from(env("AWS_CODEGURU_PROFILER_GROUP_NAME", "Other-Group")).profilingGroup());
    }

    @Test
    void profilerRegionWinsOverAwsRegion()
    {
        ProfilerSettings settings = ProfilerSettings.from(env(
                "AWS_CODEGURU_PROFILER_TARGET_REGION", "us-east-1",
                "AWS_REGION", "eu-west-2"));

        assertEquals("us-east-1", settings.region());
    }

    @Test
    void regionFallsBackToAwsRegion()
    {
        // ECS and Lambda set AWS_REGION, so a deployed task reports to its own region.
        assertEquals("eu-west-2", ProfilerSettings.from(env("AWS_REGION", "eu-west-2")).region());
    }

    @Test
    void blankValuesAreIgnored()
    {
        ProfilerSettings settings = ProfilerSettings.from(env(
                "AWS_CODEGURU_PROFILER_GROUP_NAME", " ",
                "AWS_REGION", ""));

        assertEquals("WordsCombo-ProfilingGroup", settings.profilingGroup());
        assertEquals("eu-west-1", settings.region());
    }
}
