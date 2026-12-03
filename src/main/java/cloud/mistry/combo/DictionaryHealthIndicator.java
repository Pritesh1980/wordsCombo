package cloud.mistry.combo;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Reports "dictionary" DOWN when no words loaded, since number lookups can't find anything then.
 * application.properties puts it in the readiness group only: a restart won't make the file appear.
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
