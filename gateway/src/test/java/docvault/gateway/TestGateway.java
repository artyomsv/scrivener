package docvault.gateway;

import docvault.job.contract.JobLimits;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.net.ssl.SSLContext;

/** A gateway on a free port of this computer, with its log. */
final class TestGateway implements AutoCloseable {

    private final ByteArrayOutputStream log = new ByteArrayOutputStream();
    private final SSLContext sandboxTls;
    private final GatewayServer server;

    /** A unit A. */
    TestGateway(Target jobs, Limits limits)
            throws IOException, GeneralSecurityException, StartRefusedException {
        this(jobs, Optional.empty(), limits);
    }

    TestGateway(Target jobs, Optional<Target> ai, Limits limits)
            throws IOException, GeneralSecurityException, StartRefusedException {
        TestUnit unit = TestUnit.shared();
        sandboxTls = unit.sandboxTls();
        server =
                GatewayServer.start(
                        new GatewayServer.Settings(
                                new InetSocketAddress(InetAddress.getLoopbackAddress(), 0),
                                unit.secrets().serverTls(),
                                jobs,
                                ai,
                                limits,
                                new GatewayLog(
                                        new PrintStream(log, true, StandardCharsets.UTF_8))));
    }

    /** A gateway with the real job route. It trusts only this certificate. */
    static TestGateway to(URI service, TestUnit trusted, Limits limits)
            throws IOException, GeneralSecurityException, StartRefusedException {
        return new TestGateway(
                new JobTarget(service, List.of(trusted.certificate()), TestUnit.TOKEN), limits);
    }

    /**
     * The JDK server reads its limits once in a process. A gateway must be the first server, else
     * the tests of its limits meet those of a fake one.
     */
    static void setServerLimits()
            throws IOException, GeneralSecurityException, StartRefusedException {
        new TestGateway((route, exchange, body) -> exchange.close(), Limits.PRODUCTION).close();
    }

    /** A unit B with the real AI route, for the job {@link AiSample#AGENT}. */
    static TestGateway withProvider(URI address, SSLContext trust, Duration answerTime)
            throws IOException, GeneralSecurityException, StartRefusedException {
        AiJob job = AiSample.AGENT;
        AiProvider provider =
                new AiProvider(new AiStart(address, job), AiSample.KEY, trust, answerTime);
        return new TestGateway(
                (route, exchange, body) -> exchange.sendResponseHeaders(204, -1),
                Optional.of(new AiRoute(job, provider)),
                Limits.PRODUCTION);
    }

    static TestGateway withProvider(FakeService provider, TestUnit certificate)
            throws IOException, GeneralSecurityException, StartRefusedException {
        return withProvider(provider.origin(), certificate.sandboxTls(), JobLimits.AI_TIMEOUT);
    }

    /** Sends an AI request and returns the whole answer. */
    String ask(String request, String... headers) throws IOException {
        return askAt("/ai/v1/chat/completions", request, headers);
    }

    String askAt(String target, String request, String... headers) throws IOException {
        String length = "Content-Length: " + request.getBytes(StandardCharsets.UTF_8).length;
        List<String> all = new ArrayList<>(List.of(headers));
        all.add(length);
        try (RawCall call = open()) {
            String head = head("POST " + target, all.toArray(String[]::new));
            return call.write(head + "\r\n" + request).answer();
        }
    }

    RawCall open() throws IOException {
        return RawCall.open(sandboxTls, server.address());
    }

    InetSocketAddress address() {
        return server.address();
    }

    /** Sends a request without a body and returns the whole answer. */
    String send(String requestLine, String... headers) throws IOException {
        try (RawCall call = open()) {
            return call.write(head(requestLine, headers) + "\r\n").answer();
        }
    }

    /** Request line and headers. The empty line at the end is missing. */
    static String head(String requestLine, String... headers) {
        StringBuilder head = new StringBuilder(requestLine + " HTTP/1.1\r\nHost: gateway:8443\r\n");
        head.append("Connection: close\r\n");
        for (String header : headers) {
            head.append(header).append("\r\n");
        }
        return head.toString();
    }

    /** The log, when it has this many lines: a line comes after the answer. */
    List<String> lines(int count) throws InterruptedException {
        for (int tries = 0; tries < 100 && lines().size() < count; tries++) {
            Thread.sleep(50);
        }
        return lines();
    }

    private List<String> lines() {
        return log.toString(StandardCharsets.UTF_8).lines().toList();
    }

    @Override
    public void close() {
        server.close();
    }
}
