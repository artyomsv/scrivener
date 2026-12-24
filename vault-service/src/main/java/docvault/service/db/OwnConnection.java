package docvault.service.db;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.postgresql.ds.PGSimpleDataSource;

/** A connection outside of the two pools. It has the same TLS rules (docs/spec/02, section 2). */
final class OwnConnection {

    private OwnConnection() {}

    static PGSimpleDataSource source(String url, String role, Path ca, Path passwordFile)
            throws IOException {
        PGSimpleDataSource source = new PGSimpleDataSource();
        source.setUrl(url);
        source.setUser(role);
        source.setSslMode("verify-full");
        source.setSslRootCert(ca.toString());
        source.setLogServerErrorDetail(false);
        source.setPassword(Files.readString(passwordFile).strip());
        return source;
    }
}
