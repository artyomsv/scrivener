package docvault.fakeai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import javax.net.ssl.SSLHandshakeException;

class FakeAiTest {

    private static final String KEY = "TEST-key";
    private static final String TOKENS = "inputTokens: 7\noutputTokens: 3\n";
    private static final String USAGE =
            ",\"usage\":{\"prompt_tokens\":7,\"completion_tokens\":3,\"total_tokens\":10}}";

    private FakeAi ai;

    @AfterEach
    void stop() {
        if (ai != null) {
            ai.close();
        }
    }

    @Test
    void givesAText() throws Exception {
        start("kind: TEXT\ntext: TEST-text\n" + TOKENS);

        HttpResponse<String> answer = ask();

        assertEquals(200, answer.statusCode());
        assertEquals(completion("TEST-text", "stop", USAGE), answer.body());
    }

    @Test
    void givesAToolCall() throws Exception {
        start("kind: TOOL_CALL\ntool: calculate\narguments: {\"text\":\"TEST-sum\"}\n" + TOKENS);

        HttpResponse<String> answer = ask();

        assertEquals(200, answer.statusCode());
        assertTrue(
                answer.body()
                        .contains(
                                "\"content\":null,\"tool_calls\":[{\"id\":\"TEST-call\","
                                        + "\"type\":\"function\",\"function\":{"
                                        + "\"name\":\"calculate\","
                                        + "\"arguments\":\"{\\\"text\\\":\\\"TEST-sum\\\"}\"}}]}"),
                answer::body);
        assertTrue(answer.body().endsWith("\"finish_reason\":\"tool_calls\"}]" + USAGE));
    }

    @Test
    void givesACutAnswer() throws Exception {
        start("kind: CUT\ntext: TEST-half of a\n" + TOKENS);

        assertEquals(completion("TEST-half of a", "length", USAGE), ask().body());
    }

    @Test
    void givesABrokenBody() throws Exception {
        start("kind: BROKEN_BODY\ntext: {\"id\":\"TEST-\n");

        HttpResponse<String> answer = ask();

        assertEquals(200, answer.statusCode());
        assertEquals("{\"id\":\"TEST-", answer.body());
    }

    @Test
    void givesAnAnswerWithoutTokenNumbers() throws Exception {
        start("kind: NO_USAGE\ntext: TEST-text\n");

        assertEquals(completion("TEST-text", "stop", "}"), ask().body());
        assertEquals(new Totals(1, 1, 0, 0), ai.totals());
    }

    @Test
    void gives401() throws Exception {
        start("kind: UNAUTHORIZED\ntext: TEST-no\n");

        assertError(401, "TEST-no", ask());
        assertEquals(1, ai.totals().answers());
    }

    @Test
    void gives429WithAPause() throws Exception {
        start("kind: RATE_LIMITED\ntext: TEST-slower\nretryAfterSeconds: 2\n");

        HttpResponse<String> answer = ask();

        assertError(429, "TEST-slower", answer);
        assertEquals("2", answer.headers().firstValue("Retry-After").orElseThrow());
    }

    @Test
    void gives500() throws Exception {
        start("kind: SERVER_ERROR\ntext: TEST-broken\n");

        assertError(500, "TEST-broken", ask());
    }

    @Test
    void givesARedirectAndSeesWhoFollowsIt() throws Exception {
        String script = "kind: REDIRECT\nlocation: /TEST-other\n";
        start(script + "\n" + script);

        HttpResponse<String> answer = ask();
        assertEquals(307, answer.statusCode());
        assertEquals("/TEST-other", answer.headers().firstValue("Location").orElseThrow());
        assertEquals(1, ai.requests().size());

        try (HttpClient follower =
                HttpClient.newBuilder()
                        .sslContext(ai.clientContext())
                        .followRedirects(HttpClient.Redirect.ALWAYS)
                        .build()) {
            follower.send(request(KEY).build(), HttpResponse.BodyHandlers.ofString());
        }
        assertEquals("/TEST-other", ai.requests().getLast().target());
    }

    @Test
    void givesALateAnswer() throws Exception {
        start("kind: LATE\ntext: TEST-late\ndelayMillis: 60000\n" + TOKENS);
        HttpRequest impatient = request(KEY).timeout(Duration.ofSeconds(1)).build();

        assertThrows(HttpTimeoutException.class, () -> send(impatient));
        assertEquals(1, ai.totals().answers());
    }

    @Test
    void aLateAnswerArrivesAfterItsPause() throws Exception {
        start("kind: LATE\ntext: TEST-late\ndelayMillis: 50\n" + TOKENS);
        long before = System.nanoTime();

        assertEquals(completion("TEST-late", "stop", USAGE), ask().body());
        assertTrue(System.nanoTime() - before >= Duration.ofMillis(50).toNanos());
    }

    @Test
    void givesAnAnswerThatRepeatsTheKey() throws Exception {
        start("kind: REPEATS_KEY\ntext: TEST-your key is\n" + TOKENS);

        assertEquals(completion("TEST-your key is " + KEY, "stop", USAGE), ask().body());
    }

    @Test
    void readsTheAnswersFromAFileAndCountsThem() throws Exception {
        ai = FakeAi.start(Script.load(Path.of("src/test/resources/two-answers.txt")), KEY);

        assertTrue(ask().body().contains("\"finish_reason\":\"tool_calls\""));
        String second = ask().body();

        assertTrue(second.contains("\"TEST-result: \\\"CHF 0.01\\\" \\\\ end\""), second);
        assertEquals(new Totals(2, 2, 18, 8), ai.totals());
    }

    @Test
    void anEndedScriptGivesAnError() throws Exception {
        start("kind: NO_USAGE\ntext: TEST-text\n");
        ask();

        assertError(501, "TEST-the script has no answer left", ask());
        assertEquals(new Totals(2, 1, 0, 0), ai.totals());
    }

    @Test
    void keepsHeadersAndBodyOfEachRequest() throws Exception {
        start("kind: NO_USAGE\ntext: TEST-text\n");

        send(request(KEY).header("X-Test", "TEST-header").build());

        SeenRequest seen = ai.requests().getFirst();
        assertEquals("POST", seen.method());
        assertEquals(FakeAi.PATH, seen.target());
        assertEquals("{\"model\":\"TEST-model\"}", seen.body());
        assertEquals(List.of("TEST-header"), seen.headers().get("x-test"));
        assertEquals(List.of("Bearer " + KEY), seen.headers().get("authorization"));
    }

    @Test
    void refusesAnotherKeyAndDoesNotKeepIt() throws Exception {
        start("kind: NO_USAGE\ntext: TEST-text\n");

        assertError(401, "TEST-wrong key", send(request("CANARY-other-key").build()));
        assertFalse(ai.requests().toString().contains("CANARY-"));
        assertEquals(new Totals(1, 0, 0, 0), ai.totals());
        assertEquals(200, ask().statusCode());
    }

    @Test
    void refusesAnotherPathMethodAndQuery() throws Exception {
        start("kind: NO_USAGE\ntext: TEST-text\n");
        URI query = URI.create(ai.uri() + "?TEST-query");

        assertEquals(404, send(request(KEY).uri(ai.uri().resolve("/TEST")).build()).statusCode());
        assertEquals(404, send(request(KEY).uri(query).build()).statusCode());
        assertEquals(404, send(request(KEY).GET().build()).statusCode());
        assertEquals(new Totals(3, 0, 0, 0), ai.totals());
    }

    @Test
    void neverStartsWithAKeyThatCouldBeReal() {
        Script script = Script.parse("kind: NO_USAGE\ntext: TEST-text\n");

        assertThrows(IllegalArgumentException.class, () -> FakeAi.start(script, "other-key"));
    }

    @Test
    void aClientWithoutItsCertificateRefusesTheServer() throws Exception {
        start("kind: NO_USAGE\ntext: TEST-text\n");
        HttpRequest request = request(KEY).build();

        try (HttpClient stranger = HttpClient.newHttpClient()) {
            assertThrows(
                    SSLHandshakeException.class,
                    () -> stranger.send(request, HttpResponse.BodyHandlers.ofString()));
        }
        assertEquals(new Totals(0, 0, 0, 0), ai.totals());
    }

    private void start(String script) throws IOException {
        ai = FakeAi.start(Script.parse(script), KEY);
    }

    private HttpResponse<String> ask() throws IOException, InterruptedException {
        return send(request(KEY).build());
    }

    private HttpResponse<String> send(HttpRequest request)
            throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newBuilder().sslContext(ai.clientContext()).build()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private HttpRequest.Builder request(String key) {
        return HttpRequest.newBuilder(ai.uri())
                .header("Authorization", "Bearer " + key)
                .POST(HttpRequest.BodyPublishers.ofString("{\"model\":\"TEST-model\"}"));
    }

    private static void assertError(int status, String message, HttpResponse<String> answer) {
        assertEquals(status, answer.statusCode());
        assertEquals(
                "{\"error\":{\"message\":\"" + message + "\",\"type\":\"TEST-error\"}}",
                answer.body());
    }

    private static String completion(String text, String finishReason, String end) {
        return "{\"id\":\"TEST-completion\",\"object\":\"chat.completion\",\"created\":0,"
                + "\"model\":\"TEST-model\",\"choices\":[{\"index\":0,"
                + "\"message\":{\"role\":\"assistant\",\"content\":\""
                + text
                + "\"},\"finish_reason\":\""
                + finishReason
                + "\"}]"
                + end;
    }
}
