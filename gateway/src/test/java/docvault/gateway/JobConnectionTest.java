package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpHandler;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;

/** T-GTW-09: the certificate of the service, and a service that is away or never answers. */
class JobConnectionTest {

    private static final Limits SHORT =
            new Limits(1, Duration.ofSeconds(1), Duration.ofMillis(2_500));

    @Test
    void theRightCertificateIsAccepted() throws Exception {
        TestUnit certificate = TestUnit.service();
        try (FakeService service = new FakeService(certificate);
                TestGateway gateway =
                        TestGateway.to(service.origin(), certificate, Limits.PRODUCTION)) {
            assertStatus(204, send(gateway));
        }
    }

    @Test
    void anotherCertificateIsRefused() throws Exception {
        assertNothingArrives(TestUnit.create("localhost"), TestUnit.service());
    }

    /** The certificate is trusted, but it belongs to another host. */
    @Test
    void anotherNameIsRefused() throws Exception {
        TestUnit other = TestUnit.create("other.localhost");

        assertNothingArrives(other, other);
    }

    @Test
    void aServiceThatIsAwayGivesUnavailable() throws Exception {
        TestUnit certificate = TestUnit.service();
        URI origin;
        try (FakeService service = new FakeService(certificate)) {
            origin = service.origin();
        }
        try (TestGateway gateway = TestGateway.to(origin, certificate, Limits.PRODUCTION)) {
            assertUnavailable(send(gateway));
        }
    }

    /** With one place for a request, the next call shows that the place is free again. */
    @Test
    void aServiceThatNeverAnswersHoldsNoPlace() throws Exception {
        CountDownLatch end = new CountDownLatch(1);
        for (HttpHandler silent :
                List.<HttpHandler>of(
                        exchange -> waitFor(end),
                        exchange -> {
                            exchange.sendResponseHeaders(200, 100);
                            exchange.getResponseBody().write(new byte[5]);
                            exchange.getResponseBody().flush();
                            waitFor(end);
                        })) {
            TestUnit certificate = TestUnit.service();
            try (FakeService service = new FakeService(certificate);
                    TestGateway gateway = TestGateway.to(service.origin(), certificate, SHORT)) {
                service.answerWith(silent);
                gateway.send("GET /job/v1/inputs/1", "Content-Length: 0");
                assertTrue(gateway.lines(1).getFirst().startsWith("gw route=job_input status=0 "));

                service.answerWith(exchange -> exchange.sendResponseHeaders(204, -1));
                assertStatus(204, send(gateway));
            }
        }
    }

    /** The client reads the body in another thread than the one that the clock interrupts. */
    @Test
    void aSandboxThatNeverEndsItsBodyHoldsNoPlace() throws Exception {
        Limits limits = new Limits(1, Duration.ofSeconds(1), Duration.ofMinutes(1));
        TestUnit certificate = TestUnit.service();
        try (FakeService service = new FakeService(certificate);
                TestGateway gateway = TestGateway.to(service.origin(), certificate, limits)) {
            String head = TestGateway.head("POST /job/v1/key", "Content-Length: 5");
            try (RawCall call = gateway.open().write(head + "\r\nT")) {
                assertTrue(call.closesWithin(10_000));
            }
            assertTrue(gateway.lines(1).getFirst().startsWith("gw route=job_key status=0 "));

            assertStatus(204, send(gateway));
        }
    }

    private static void assertNothingArrives(TestUnit ofService, TestUnit trusted)
            throws Exception {
        try (FakeService service = new FakeService(ofService);
                TestGateway gateway =
                        TestGateway.to(service.origin(), trusted, Limits.PRODUCTION)) {
            assertUnavailable(send(gateway));
            assertEquals(List.of(), service.calls());
        }
    }

    private static String send(TestGateway gateway) throws Exception {
        return gateway.send("POST /job/v1/result", "Content-Length: 0", "X-Docvault-End: ok");
    }

    private static void waitFor(CountDownLatch end) {
        try {
            end.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void assertUnavailable(String answer) {
        assertStatus(503, answer);
        assertTrue(answer.contains("\r\nRetry-after: 1\r\n"), answer);
        assertTrue(answer.contains("\"code\":\"service_unavailable\""), answer);
    }

    private static void assertStatus(int status, String answer) {
        assertTrue(answer.startsWith("HTTP/1.1 " + status + " "), answer);
    }
}
