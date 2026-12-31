package docvault.service.deletion;

import io.smallrye.config.ConfigMapping;
import java.nio.file.Path;

/** The client that deletes a login (docs/spec/09, section 11.1). No value has a default. */
@ConfigMapping(prefix = "docvault.accounts")
interface AccountsConfig {

    /** The file with the secret of the client "docvault-accounts". */
    Path secretFile();
}
