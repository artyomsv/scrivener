package docvault.gateway;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/** The certificate of one unit, as the runner makes it, and a sandbox that trusts only this one. */
final class TestUnit {

    static final String TOKEN = "CANARY-job-token";

    private static final String ALIAS = "gateway";

    private static TestUnit shared;
    private static TestUnit service;

    private final byte[] keyStore;
    private final String password;

    private TestUnit(byte[] keyStore, String password) {
        this.keyStore = keyStore;
        this.password = password;
    }

    /** One certificate for many tests, because each one takes a second. */
    static synchronized TestUnit shared() throws IOException {
        if (shared == null) {
            shared = create("gateway");
        }
        return shared;
    }

    /** Key and certificate of the fake service, which is its own CA. */
    static synchronized TestUnit service() throws IOException {
        if (service == null) {
            service = create("localhost");
        }
        return service;
    }

    static TestUnit create(String host) throws IOException {
        String password = "CANARY-" + UUID.randomUUID();
        Path folder = Files.createTempDirectory("TEST-unit-");
        Path file = folder.resolve("unit.p12");
        try {
            runKeytool(file, password, host);
            return new TestUnit(Files.readAllBytes(file), password);
        } finally {
            Files.deleteIfExists(file);
            Files.delete(folder);
        }
    }

    byte[] keyStore() {
        return keyStore.clone();
    }

    String password() {
        return password;
    }

    /** The text for the standard input of the gateway. */
    String startText() {
        return "{\"jobToken\":\"%s\",\"keyStore\":\"%s\",\"keyStorePassword\":\"%s\"}"
                .formatted(TOKEN, Base64.getEncoder().encodeToString(keyStore), password);
    }

    /** The same for a unit B. */
    String startTextWithAiKey() {
        return startText().replaceFirst("\\{", "{\"aiKey\":\"" + AiSample.KEY + "\",");
    }

    StartSecrets secrets() throws StartRefusedException {
        return StartSecrets.fromText(
                new ByteArrayInputStream(startText().getBytes(StandardCharsets.UTF_8)), false);
    }

    Certificate certificate() throws IOException, GeneralSecurityException {
        return store().getCertificate(ALIAS);
    }

    String certificatePem() throws IOException, GeneralSecurityException {
        return "-----BEGIN CERTIFICATE-----\n"
                + Base64.getMimeEncoder().encodeToString(certificate().getEncoded())
                + "\n-----END CERTIFICATE-----\n";
    }

    SSLContext sandboxTls() throws IOException, GeneralSecurityException {
        KeyStore trusted = KeyStore.getInstance("PKCS12");
        trusted.load(null, null);
        trusted.setCertificateEntry(ALIAS, certificate());
        TrustManagerFactory trust =
                TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(trusted);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, trust.getTrustManagers(), null);
        return context;
    }

    private KeyStore store() throws IOException, GeneralSecurityException {
        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(new ByteArrayInputStream(keyStore), password.toCharArray());
        return store;
    }

    /** The JDK has no public class that makes a certificate, but it has this program. */
    private static void runKeytool(Path file, String password, String host) throws IOException {
        String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
        String options =
                "-genkeypair -alias gateway -keyalg EC -groupname secp256r1 -dname CN=gateway"
                        + " -validity 1 -storetype PKCS12"
                        + " -storepass:env TEST_PASSWORD -keystore";
        ProcessBuilder command = new ProcessBuilder(keytool);
        command.command().addAll(List.of(options.split(" ", -1)));
        command.command().addAll(List.of(file.toString(), "-ext", "san=dns:" + host));
        command.environment().put("TEST_PASSWORD", password);
        Process process = command.redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (process.onExit().join().exitValue() != 0) {
            throw new IllegalStateException("keytool failed: " + output);
        }
    }
}
