package docvault.service.account;

import io.smallrye.config.ConfigMapping;
import java.nio.file.Path;

/** The login with Keycloak (docs/spec/01, section 12). No value has a default. */
@ConfigMapping(prefix = "docvault.login")
interface LoginConfig {

    /** The address of the realm. The browser sees the same one. */
    String url();

    /** The file with the CA of Keycloak. */
    Path ca();

    /** The file with the secret of the client "docvault-web". */
    Path secretFile();
}
