package docvault.service.export;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import java.time.Duration;

/** The limits of an export: L26 and L64 (docs/spec/README.md, section 14). */
@ConfigMapping(prefix = "docvault.export")
public interface ExportLimits {

    /** So long a person can load the parts after one fresh check. */
    @WithDefault("4h")
    Duration planTtl();

    /** The originals of one part. */
    @WithDefault("1000000000")
    long partBytes();
}
