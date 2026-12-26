package docvault.service.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The way of a call: check of the caller, handler, answer. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("NFR-66")
class InternalServerTest {

    @Inject TestServer server;

    @AfterEach
    void stop() {
        server.stop();
    }

    @Test
    void aRefusedCallerReachesNoHandler() throws Exception {
        AtomicBoolean reached = new AtomicBoolean();
        server.start(
                call -> {
                    throw new Refusal(ErrorCode.ROLE_MISSING);
                },
                call -> reached.set(true));

        assertRefused(
                ErrorCode.ROLE_MISSING,
                server.send(server.output(BodyPublishers.ofString("CANARY-body"))));
        assertFalse(reached.get());
    }

    @Test
    void aRouteWithoutAHandlerRefusesAlsoAKnownCaller() throws Exception {
        server.start(TestServer.EACH_CALLER, Map.of());

        assertRefused(
                ErrorCode.SERVICE_UNAVAILABLE, server.send(server.output(BodyPublishers.noBody())));
    }

    @Test
    void theCheckAndTheHandlerRunOnAVirtualThread() throws Exception {
        CompletableFuture<Boolean> check = new CompletableFuture<>();
        CompletableFuture<Boolean> handler = new CompletableFuture<>();
        server.start(
                call -> check.complete(Thread.currentThread().isVirtual()),
                call -> {
                    handler.complete(Thread.currentThread().isVirtual());
                    TestServer.answer(call);
                });

        assertEquals(204, server.send(server.output(BodyPublishers.noBody())).statusCode());
        assertTrue(check.get(20, TimeUnit.SECONDS));
        assertTrue(handler.get(20, TimeUnit.SECONDS));
    }

    /** One handler fails, and the other one forgets its answer. */
    @Test
    void ourOwnFaultShowsNoText() {
        server.start(
                TestServer.EACH_CALLER,
                call -> {
                    if (call.route() == InternalRoute.OUTPUT) {
                        throw new IllegalStateException("CANARY-message");
                    }
                });
        CompletableFuture<HttpResponse<String>> failed = new CompletableFuture<>();
        CompletableFuture<HttpResponse<String>> forgotten = new CompletableFuture<>();

        List<JsonObject> lines =
                LogLines.ofRequests(() -> {
                    failed.complete(server.sendAndWait(server.output(BodyPublishers.noBody())));
                    forgotten.complete(
                            server.sendAndWait(server.request("/job/v1/inputs/0").build()));
                });

        assertRefused(ErrorCode.INTERNAL_ERROR, failed.join());
        assertRefused(ErrorCode.INTERNAL_ERROR, forgotten.join());
        assertFalse(lines.toString().contains("CANARY-"), lines::toString);
        assertEquals(
                List.of("/job/v1/outputs/{number}", "/job/v1/inputs/{number}"),
                lines.stream()
                        .filter(line -> line.getString("event").equals("request_failed"))
                        .map(line -> line.getString("route"))
                        .toList());
    }

    private static void assertRefused(ErrorCode code, HttpResponse<String> response) {
        assertEquals(code.status(), response.statusCode(), response::body);
        assertEquals(code.toString(), new JsonObject(response.body()).getString("code"));
        assertFalse(response.body().contains("CANARY-"), response::body);
    }
}
