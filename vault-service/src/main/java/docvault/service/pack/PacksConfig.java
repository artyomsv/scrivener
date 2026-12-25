package docvault.service.pack;

import io.smallrye.config.ConfigMapping;
import java.util.List;
import java.util.Optional;

/** Which packs the core uses (docs/spec/README, section 13.2). */
@ConfigMapping(prefix = "docvault.packs")
interface PacksConfig {

    /** The IDs. A missing list is refused as soon as there is a pack to choose. */
    Optional<List<String>> enabled();
}
