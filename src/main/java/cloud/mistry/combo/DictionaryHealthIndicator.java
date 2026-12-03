package cloud.mistry.combo;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Reports "dictionary" DOWN when no words loaded, since number lookups can't find anything then.
 * application.properties adds it to the readiness group but not liveness, because a restart won't make the
 * file appear. The root /actuator/health includes every indicator, so it goes DOWN too.
 */
@Component
class DictionaryHealthIndicator implements HealthIndicator
{
    private final Combo combo;

    DictionaryHealthIndicator(Combo combo)
    {
        this.combo = combo;
    }

    @Override
    public Health health()
    {
        return combo.hasDictionary() ? Health.up().build() : Health.down().build();
    }
}
