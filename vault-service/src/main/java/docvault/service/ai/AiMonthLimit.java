package docvault.service.ai;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.math.BigDecimal;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * L55, the most that the AI may cost for one user in one month (docs/spec/06, section 5). It is the
 * default of a user and the highest limit that a user can set. The configuration has it in CHF.
 */
@Singleton
public class AiMonthLimit {

    private static final String KEY = "docvault.ai.month-limit";

    /** 1 CHF is 1,000,000 micro-CHF. */
    private static final int DIGITS_OF_MICROS = 6;

    /** Whole Rappen, as a person writes an amount. */
    private static final int DIGITS_AFTER_THE_POINT = 2;

    private static final BigDecimal TOO_MUCH = new BigDecimal("10000000");

    private final long micros;

    @Inject
    AiMonthLimit(@ConfigProperty(name = KEY, defaultValue = "20.00") BigDecimal francs) {
        if (francs.signum() < 0
                || francs.compareTo(TOO_MUCH) >= 0
                || francs.scale() > DIGITS_AFTER_THE_POINT) {
            throw new IllegalStateException(KEY + " is no amount in CHF");
        }
        this.micros = francs.movePointRight(DIGITS_OF_MICROS).longValueExact();
    }

    /** Makes this object at the start, so a wrong amount stops the start and not a request. */
    void check(@Observes StartupEvent event) {}

    public long micros() {
        return micros;
    }
}
