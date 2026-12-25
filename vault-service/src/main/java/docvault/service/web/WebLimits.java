package docvault.service.web;

import io.quarkus.runtime.annotations.StaticInitSafe;
import io.quarkus.runtime.configuration.MemorySize;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * The limits L20 and L21 (docs/spec/README.md, section 14). Quarkus makes JsonBody before it reads
 * the other groups of the configuration. StaticInitSafe makes this group ready at that time.
 */
@StaticInitSafe
@ConfigMapping(prefix = "docvault.web")
interface WebLimits {

    @WithDefault("1M")
    MemorySize maxJson();

    /** The size of a page when the request names none. */
    @WithDefault("50")
    int pageSize();
}
