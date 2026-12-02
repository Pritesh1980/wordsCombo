package cloud.mistry.combo;

import java.util.Map;

/**
 * AWS CodeGuru Profiler settings, read from environment variables (the same names the profiler agent uses):
 * <ul>
 *     <li>{@code AWS_CODEGURU_PROFILER_ENABLED}: set to {@code false} to skip the profiler, e.g. when running locally.</li>
 *     <li>{@code AWS_CODEGURU_PROFILER_GROUP_NAME}: defaults to {@code WordsCombo-ProfilingGroup}.</li>
 *     <li>{@code AWS_CODEGURU_PROFILER_TARGET_REGION}, then {@code AWS_REGION}: defaults to {@code eu-west-1}.</li>
 * </ul>
 */
final class ProfilerSettings
{
    static final String DEFAULT_PROFILING_GROUP = "WordsCombo-ProfilingGroup";
    static final String DEFAULT_REGION = "eu-west-1";

    private final boolean enabled;
    private final String profilingGroup;
    private final String region;

    private ProfilerSettings(boolean enabled, String profilingGroup, String region)
    {
        this.enabled = enabled;
        this.profilingGroup = profilingGroup;
        this.region = region;
    }

    static ProfilerSettings from(Map<String, String> environment)
    {
        boolean enabled = !"false".equalsIgnoreCase(trimmed(environment.get("AWS_CODEGURU_PROFILER_ENABLED")));
        String group = firstNonBlank(environment.get("AWS_CODEGURU_PROFILER_GROUP_NAME"), DEFAULT_PROFILING_GROUP);
        String region = firstNonBlank(environment.get("AWS_CODEGURU_PROFILER_TARGET_REGION"),
                                      firstNonBlank(environment.get("AWS_REGION"), DEFAULT_REGION));
        return new ProfilerSettings(enabled, group, region);
    }

    boolean enabled()
    {
        return enabled;
    }

    String profilingGroup()
    {
        return profilingGroup;
    }

    String region()
    {
        return region;
    }

    private static String trimmed(String value)
    {
        return value == null ? null : value.trim();
    }

    private static String firstNonBlank(String value, String fallback)
    {
        String candidate = trimmed(value);
        return candidate == null || candidate.isEmpty() ? fallback : candidate;
    }
}
