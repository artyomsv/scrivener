package docvault.service.corpus;

import io.smallrye.config.ConfigMapping;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** The keys of the corpus (docs/spec/06, section 16.4). */
@ConfigMapping(prefix = "docvault.corpus")
interface CorpusConfig {

    /** The PEM file with the private and the public half. It has no default. */
    Path signingKey();

    /** One PEM file for each older public key. */
    Optional<List<Path>> oldPublicKeys();
}
