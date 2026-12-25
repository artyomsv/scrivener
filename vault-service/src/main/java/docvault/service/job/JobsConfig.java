package docvault.service.job;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/** Values of the job engine (docs/spec/04, section 22). */
@ConfigMapping(prefix = "docvault.jobs")
interface JobsConfig {

    /** The internal port (docs/spec/README.md, section 13.3). */
    @WithDefault("8444")
    int port();
}
