package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.security.GeneralSecurityException;
import java.security.cert.CertPathBuilderException;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-OPS-11 for the browser: "web" and Keycloak show a certificate that counts only with our CA and
 * only for their own name. ci/tls-cases.sh has the connections inside the stack.
 */
@Covers("NFR-07")
class TlsTest {

    private static final String WEB = Stack.APP + "/";

    private enum Verdict {
        ACCEPTED,
        OTHER_CA,
        WRONG_NAME
    }

    @ParameterizedTest
    @CsvSource({
        // The certificate of the other one of the two, by its port
        WEB + ", https://id.localhost:8443/",
        Stack.REALM + ", https://app.localhost:8444/realms/docvault"
    })
    void onlyOurCaAndTheRightNameCount(String address, String wrongName) throws Exception {
        try (HttpClient browser = Stack.client();
                HttpClient withoutOurCa =
                        HttpClient.newBuilder().connectTimeout(Stack.LIMIT).build()) {
            assertEquals(Verdict.ACCEPTED, verdict(browser, address));
            assertEquals(Verdict.OTHER_CA, verdict(withoutOurCa, address));
            assertEquals(Verdict.WRONG_NAME, verdict(browser, wrongName));
        }
    }

    /** Shows that the test above can fail: a client that does not look at the name gets through. */
    @Test
    void aClientWithoutACheckOfTheNameIsSeen() throws Exception {
        assertEquals(Verdict.ACCEPTED, verdict(() -> shakeHandsWithoutName("id.localhost", 8443)));
    }

    private interface Call {
        void run() throws IOException, InterruptedException, GeneralSecurityException;
    }

    private static Verdict verdict(HttpClient client, String address)
            throws IOException, InterruptedException, GeneralSecurityException {
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(address)).timeout(Stack.LIMIT).build();
        return verdict(() -> client.send(request, BodyHandlers.discarding()));
    }

    /** Another fault, such as a server that is away, is no refusal and stays an error. */
    private static Verdict verdict(Call call)
            throws IOException, InterruptedException, GeneralSecurityException {
        try {
            call.run();
            return Verdict.ACCEPTED;
        } catch (SSLException e) {
            for (Throwable cause = e; cause != null; cause = cause.getCause()) {
                if (cause instanceof CertPathBuilderException) {
                    return Verdict.OTHER_CA;
                }
                if (String.valueOf(cause.getMessage()).contains("No subject alternative")) {
                    return Verdict.WRONG_NAME;
                }
            }
            throw e;
        }
    }

    /** A plain TLS socket of Java checks the CA, but not the name. */
    private static void shakeHandsWithoutName(String host, int port)
            throws IOException, GeneralSecurityException {
        try (SSLSocket socket =
                (SSLSocket) Stack.context().getSocketFactory().createSocket(host, port)) {
            socket.setSoTimeout(Math.toIntExact(Stack.LIMIT.toMillis()));
            socket.startHandshake();
        }
    }
}
