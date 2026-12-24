package docvault.service.db;

import io.smallrye.config.ConfigMapping;
import java.nio.file.Path;

/** The two connection pools (docs/spec/02, section 2). No value has a default. */
@ConfigMapping(prefix = "docvault.db")
interface PoolsConfig {

    Login app();

    Login worker();

    interface Login {

        String url();

        /** The file with the CA of the server. */
        Path ca();

        Path passwordFile();
    }
}
