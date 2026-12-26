package docvault.service.session;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import java.time.Duration;

/** The times of a vault session: L01, L02 and L03 (docs/spec/README.md, section 14). */
@ConfigMapping(prefix = "docvault.session")
public interface SessionLimits {

    @WithDefault("15m")
    Duration idle();

    @WithDefault("60m")
    Duration total();

    /**
     * The longest login of Keycloak. Its value is in application.yml, where a test compares it with
     * the realm.
     */
    Duration loginMax();

    /** The UI warns this long before a lock. */
    @WithDefault("2m")
    Duration warning();
}
