package docvault.fakeai;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.List;
import java.util.UUID;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/** A new key and certificate for "localhost", and the TLS settings of both sides. */
record TestTls(SSLContext server, SSLContext client) {

    private static final String ALIAS = "test";

    static TestTls create() throws IOException {
        char[] password = UUID.randomUUID().toString().toCharArray();
        try {
            KeyStore keys = makeKeyPair(password);
            KeyManagerFactory own =
                    KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            own.init(keys, password);
            SSLContext server = SSLContext.getInstance("TLS");
            server.init(own.getKeyManagers(), null, null);
            return new TestTls(server, clientThatTrusts(keys));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No test certificate", e);
        }
    }

    private static SSLContext clientThatTrusts(KeyStore keys)
            throws IOException, GeneralSecurityException {
        KeyStore trusted = KeyStore.getInstance("PKCS12");
        trusted.load(null, null);
        trusted.setCertificateEntry(ALIAS, keys.getCertificate(ALIAS));
        TrustManagerFactory trust =
                TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(trusted);
        SSLContext client = SSLContext.getInstance("TLS");
        client.init(null, trust.getTrustManagers(), null);
        return client;
    }

    private static KeyStore makeKeyPair(char[] password)
            throws IOException, GeneralSecurityException {
        Path folder = Files.createTempDirectory("TEST-tls-");
        Path file = folder.resolve("tls.p12");
        try {
            runKeytool(file, password);
            KeyStore store = KeyStore.getInstance("PKCS12");
            try (InputStream content = Files.newInputStream(file)) {
                store.load(content, password);
            }
            return store;
        } finally {
            Files.deleteIfExists(file);
            Files.delete(folder);
        }
    }

    /** The JDK has no public class that makes a certificate, but it has this program. */
    private static void runKeytool(Path file, char[] password) throws IOException {
        String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
        ProcessBuilder command =
                new ProcessBuilder(
                        List.of(
                                keytool,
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
                                "san=dns:localhost",
                                "-validity",
                                "1",
                                "-storetype",
                                "PKCS12",
                                "-keystore",
                                file.toString(),
                                "-storepass:env",
                                "TEST_PASSWORD"));
        command.environment().put("TEST_PASSWORD", new String(password));
        Process process = command.redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (process.onExit().join().exitValue() != 0) {
            throw new IllegalStateException("keytool failed: " + output);
        }
    }
}
