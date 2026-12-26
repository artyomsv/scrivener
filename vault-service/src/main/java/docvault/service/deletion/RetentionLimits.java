package docvault.service.deletion;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import java.time.Duration;

/** How long data stay after their use: L73 (docs/spec/README.md, section 14). */
@ConfigMapping(prefix = "docvault.retention")
public interface RetentionLimits {

    /** Files of the delete list. */
    @WithDefault("40d")
    Duration deleteList();
}
