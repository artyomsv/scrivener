package docvault.stack;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * The addresses of the running local stack, and the files that deploy/local/init.sh made for it.
 */
final class Stack {

    static final String APP = "https://app.localhost:8443";

    static final String REALM = "https://id.localhost:8444/realms/docvault";

    static final Duration LIMIT = Duration.ofSeconds(20);

    private static final Path FOLDER = Path.of(System.getProperty("docvault.stack.folder"));

    private Stack() {}

    static Path path(String name) {
        return FOLDER.resolve(name);
    }

    /** A file below deploy/local, for example "secrets/oidc_web". */
    static String file(String name) throws IOException {
        return Files.readString(FOLDER.resolve(name));
    }

    /** "Name" or "Password" of the person in the file "login", the output of create-user.sh. */
    static String ofLogin(String word) throws IOException {
        return ofLogin("login", word);
    }

    /** The same for another person. */
    static String ofLogin(String file, String word) throws IOException {
        for (String line : file(file).lines().toList()) {
            if (line.startsWith(word + ":")) {
                return line.substring(word.length() + 1).strip();
            }
        }
        throw new IllegalStateException("the file " + file + " has no " + word);
    }

    /** For ci/test-stack.sh, which reads the file after the tests. */
    static void write(String name, String content) throws IOException {
        Files.writeString(FOLDER.resolve(name), content);
    }

    /** Trusts only the CA of the stack, as a browser does that has no other one. */
    static HttpClient client() throws IOException, GeneralSecurityException {
        return HttpClient.newBuilder().sslContext(context()).connectTimeout(LIMIT).build();
    }

    static SSLContext context() throws IOException, GeneralSecurityException {
        KeyStore trusted = KeyStore.getInstance("PKCS12");
        trusted.load(null, null);
        try (InputStream ca = Files.newInputStream(FOLDER.resolve("secrets/tls/ca.crt"))) {
            trusted.setCertificateEntry(
                    "ca", CertificateFactory.getInstance("X.509").generateCertificate(ca));
        }
        TrustManagerFactory trust =
                TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(trusted);
        SSLContext context = SSLContext.getInstance("TLSv1.3");
        context.init(null, trust.getTrustManagers(), null);
        return context;
    }
}
