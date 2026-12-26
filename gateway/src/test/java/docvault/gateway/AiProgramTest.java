package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.job.contract.JobLimits;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.Base64;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** T-GTW-02: the installed program as the gateway of a unit B, and its memory. */
class AiProgramTest {

    private static final String STORE_PASSWORD = "TEST-password";

    @TempDir Path folder;

    private InstalledProgram program;
    private TestUnit certificate;
    private FakeService provider;

    @BeforeEach
    void prepare() throws Exception {
        certificate = TestUnit.service();
        provider = new FakeService(certificate);
        provider.answerWith(exchange -> {
            byte[] body = AiSample.ANSWER.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        });
        program = new InstalledProgram(folder);
        program.environment().put("JAVA_OPTS", InstalledProgram.CONTAINER_MEMORY + trust());
        program.environment().put(StartValues.END_AFTER, "60");
        program.environment().put(AiStart.ORIGIN, provider.origin().toString());
        program.environment().put(AiStart.PATH, "/TEST-path/v1/chat/completions");
        program.environment().put(AiStart.AUTH, "BEARER");
        program.environment().put(AiStart.MODEL, "TEST-model");
        program.environment().put(AiStart.TOOLS, "AGENT");
        program.environment().put(AiStart.MAX_OUTPUT_PER_CALL, "4096");
    }

    /** The program trusts the CAs of its Java runtime. Here this list holds only the fake one. */
    private String trust() throws Exception {
        KeyStore trusted = KeyStore.getInstance("PKCS12");
        trusted.load(null, null);
        trusted.setCertificateEntry("test", certificate.certificate());
        Path file = folder.resolve("trust.p12");
        try (OutputStream out = Files.newOutputStream(file)) {
            trusted.store(out, STORE_PASSWORD.toCharArray());
        }
        return " -Djavax.net.ssl.trustStore="
                + file
                + " -Djavax.net.ssl.trustStorePassword="
                + STORE_PASSWORD;
    }

    @AfterEach
    void stop() {
        program.close();
        provider.close();
    }

    /** A sign outside of Latin-1 doubles the memory of a text in Java. */
    @Test
    void requestsOfTheLargestSizeStayUnderTheMemoryLimit() throws Exception {
        startUnitB();
        String image =
                "data:image/png;base64," + Base64.getEncoder().encodeToString(new byte[2_000_000]);

        assertAnswered(filled("\"content\": \"\u20ac", "\""));
        assertAnswered(
                filled(
                        "\"content\": [{\"type\": \"image_url\", \"image_url\": {\"url\": \""
                                + image
                                + "\"}}, {\"type\": \"text\", \"text\": \"\u20ac",
                        "\"}]"));

        assertEquals(2, provider.calls().size());
        for (FakeService.Call call : provider.calls()) {
            assertEquals("POST /TEST-path/v1/chat/completions", call.line());
            assertTrue(call.body().count() > JobLimits.MAX_AI_REQUEST_BYTES - 100, call::toString);
        }
        String memory = program.memory().toString();
        // The test report keeps it, so everybody can see how much is left.
        System.out.println(memory);
        assertTrue(program.peakMemoryKib() < 192L * 1024, memory);
        program.waitForLines(2, "gw route=ai status=200 ms=");
        assertFalse((program.output() + program.errors()).contains(AiSample.KEY));
    }

    @Test
    void aUnitBNeedsItsKey() throws Exception {
        program.start();
        program.send(TestUnit.shared().startText());

        assertEquals(Gateway.START_REFUSED, program.exitCode());
        assertEquals("gw start_refused value=standard_input", program.output().strip());
    }

    private void startUnitB() throws Exception {
        program.start();
        program.send(TestUnit.shared().startTextWithAiKey());
        program.waitUntilItListens();
    }

    /** One message with so much text that the request has exactly 8 MiB. */
    private static String filled(String start, String end) {
        String empty = AiSample.messages("{\"role\": \"user\", " + start + end + "}");
        int bytes = empty.getBytes(StandardCharsets.UTF_8).length;
        String text = "a".repeat(JobLimits.MAX_AI_REQUEST_BYTES - bytes);
        return AiSample.messages("{\"role\": \"user\", " + start + text + end + "}");
    }

    private void assertAnswered(String request) throws Exception {
        int length = request.getBytes(StandardCharsets.UTF_8).length;
        assertEquals(JobLimits.MAX_AI_REQUEST_BYTES, length);
        try (RawCall call = program.open()) {
            String head =
                    TestGateway.head("POST /ai/v1/chat/completions", "Content-Length: " + length);
            String answer = call.write(head + "\r\n" + request).answer();
            assertTrue(answer.startsWith("HTTP/1.1 200 "), answer);
            assertTrue(answer.contains("TEST-answer"), answer);
        }
    }
}
