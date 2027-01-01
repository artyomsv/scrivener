package docvault.service.ops;

import docvault.service.corpus.TestCorpusKey;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * Makes a new certificate for "localhost" and its key in a temporary folder, and starts the
 * TestIssuer with it. The service has no mode without TLS or without a login, also not in a test.
 * The corpus key and the settings of the storage are here too, because each start needs them.
 */
public final class TestCertificate implements QuarkusTestResourceLifecycleManager {

    /** The certificate has this name too. No name server knows it. */
    public static final String STORAGE_HOST = "storage.invalid";

    private static final String ALIAS = "test";

    private Path folder;
    private TestIssuer issuer;

    @Override
    public Map<String, String> start() {
        try {
            folder = Files.createTempDirectory("CANARY-tls-");
            char[] password = UUID.randomUUID().toString().toCharArray();
            KeyStore store = makeKeyPair(password);
            Files.writeString(
                    certificate(), pem("CERTIFICATE", store.getCertificate(ALIAS).getEncoded()));
            Files.writeString(
                    key(), pem("PRIVATE KEY", store.getKey(ALIAS, password).getEncoded()));
            Files.writeString(loginSecret(), "CANARY-secret-" + UUID.randomUUID());
            Files.writeString(accountsSecret(), "CANARY-secret-" + UUID.randomUUID());
            Files.writeString(storageSecret(), "CANARY-secret-" + UUID.randomUUID());
            issuer = TestIssuer.start(serverContext(store, password));
            new TestCorpusKey().write(corpusKey());
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("No test certificate", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("No test certificate", e);
        }
        Map<String, String> settings = new HashMap<>(storage());
        settings.put("docvault.tls.certificate", certificate().toString());
        settings.put("docvault.tls.key", key().toString());
        settings.put("docvault.login.url", issuer.url());
        settings.put("docvault.login.ca", certificate().toString());
        settings.put("docvault.login.secret-file", loginSecret().toString());
        settings.put("docvault.accounts.secret-file", accountsSecret().toString());
        settings.put("docvault.corpus.signing-key", corpusKey().toString());
        return settings;
    }

    /**
     * Good values without a storage. The client refuses this machine as S3, so it sends nothing and
     * waits for nobody.
     */
    private Map<String, String> storage() {
        return Map.of(
                "docvault.storage.endpoint", "https://localhost:8333",
                "docvault.storage.region", "us-east-1",
                "docvault.storage.ca", certificate().toString(),
                "docvault.storage.key-id", "CANARY-key",
                "docvault.storage.secret-file", storageSecret().toString(),
                "docvault.storage.buckets.vault", "vault",
                "docvault.storage.buckets.control", "control");
    }

    @Override
    public void stop() {
        if (issuer != null) {
            issuer.stop();
        }
        if (folder == null) {
            return;
        }
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(file);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A client that trusts only this certificate. */
    public static HttpClient clientFor(Path certificate) {
        try (InputStream file = Files.newInputStream(certificate)) {
            Certificate trusted = CertificateFactory.getInstance("X.509").generateCertificate(file);
            KeyStore store = KeyStore.getInstance("PKCS12");
            store.load(null, null);
            store.setCertificateEntry(ALIAS, trusted);
            TrustManagerFactory trust =
                    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trust.init(store);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, trust.getTrustManagers(), null);
            return HttpClient.newBuilder().sslContext(context).build();
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("No client for the test certificate", e);
        }
    }

    public Path certificate() {
        return folder.resolve("tls.crt");
    }

    Path key() {
        return folder.resolve("tls.key");
    }

    private Path loginSecret() {
        return folder.resolve("login-secret");
    }

    private Path accountsSecret() {
        return folder.resolve("accounts-secret");
    }

    private Path storageSecret() {
        return folder.resolve("storage-secret");
    }

    private static SSLContext serverContext(KeyStore store, char[] password)
            throws GeneralSecurityException {
        KeyManagerFactory keys =
                KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(store, password);
        SSLContext context = SSLContext.getInstance("TLSv1.3");
        context.init(keys.getKeyManagers(), null, null);
        return context;
    }

    Path corpusKey() {
        return folder.resolve("corpus.key");
    }

    /** The JDK has no public class that makes a certificate, but it has this program. */
    private KeyStore makeKeyPair(char[] password)
            throws IOException, InterruptedException, GeneralSecurityException {
        Path file = folder.resolve("tls.p12");
        ProcessBuilder keytool =
                // nosemgrep: command-injection-process-builder the words are our own, no shell
                new ProcessBuilder(
                        List.of(
                                Path.of(System.getProperty("java.home"), "bin", "keytool")
                                        .toString(),
                                "-genkeypair",
                                "-alias",
                                ALIAS,
                                "-keyalg",
                                "EC",
                                "-groupname",
                                "secp256r1",
                                "-dname",
                                "CN=TEST-localhost",
                                "-ext",
                                "san=dns:localhost,dns:storage.invalid",
                                "-validity",
                                "1",
                                "-storetype",
                                "PKCS12",
                                "-keystore",
                                file.toString(),
                                "-storepass:env",
                                "TEST_PASSWORD"));
        keytool.environment().put("TEST_PASSWORD", new String(password));
        Process process = keytool.redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (process.waitFor() != 0) {
            throw new IllegalStateException(output);
        }
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream content = Files.newInputStream(file)) {
            store.load(content, password);
        }
        return store;
    }

    public static String pem(String type, byte[] content) {
        String text = Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(content);
        return "-----BEGIN " + type + "-----\n" + text + "\n-----END " + type + "-----\n";
    }
}
