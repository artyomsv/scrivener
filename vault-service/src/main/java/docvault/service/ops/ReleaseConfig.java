package docvault.service.ops;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;

/** Where the version of the release comes from (docs/spec/11, section 11.4). */
@ConfigMapping(prefix = "docvault.release")
interface ReleaseConfig {

    /** The mounted file. It holds only the version, for example 0.0.1. */
    Optional<Path> versionFile();

    /** The answer when there is no file, as in local use. */
    @WithDefault("local")
    String defaultText();

    @WithDefault("10s")
    Duration readEvery();
}
