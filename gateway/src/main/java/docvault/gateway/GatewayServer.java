package docvault.gateway;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Semaphore;
import javax.net.ssl.SSLContext;

// Copied from artyomsv/code-spire, commit 992eb3a85c14779ce81e61636064776f7db4d022, and changed:
// spire-model-proxy/src/main/java/dev/codespire/modelproxy/ModelProxy.java, FSL-1.1-ALv2.
/** Listens with TLS, checks route and limits, and gives each permitted call to its target. */
final class GatewayServer implements AutoCloseable {

    /**
     * What a gateway needs to start.
     *
     * @param jobs gets the calls of the job routes
     * @param ai empty in a unit A: there, the AI path does not exist
     */
    record Settings(
            InetSocketAddress address,
            SSLContext tls,
            Target jobs,
            Optional<Target> ai,
            Limits limits,
            GatewayLog log) {}

    private final Settings settings;
    private final Semaphore places;
    private final HttpsServer server;
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final ScheduledThreadPoolExecutor timer =
            new ScheduledThreadPoolExecutor(
                    1, Thread.ofPlatform().daemon().name("request-clock").factory());

    private GatewayServer(Settings settings, HttpsServer server) {
        this.settings = settings;
        this.places = new Semaphore(settings.limits().requests());
        this.server = server;
        timer.setRemoveOnCancelPolicy(true);
    }

    static GatewayServer start(Settings settings) throws IOException {
        ServerLimits.apply();
        HttpsServer server = HttpsServer.create(settings.address(), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(settings.tls()));
        GatewayServer gateway = new GatewayServer(settings, server);
        server.setExecutor(gateway::execute);
        server.createContext("/", gateway::handle);
        server.start();
        return gateway;
    }

    InetSocketAddress address() {
        return server.getAddress();
    }

    @Override
    public void close() {
        server.stop(0);
        threads.shutdownNow();
        timer.shutdownNow();
    }

    /** The server calls this when the first byte of a request is there. */
    private void execute(Runnable request) {
        threads.execute(() -> RequestClock.run(settings.limits(), timer, request));
    }

    /** After an exception, the server closes the connection. */
    private void handle(HttpExchange exchange) throws IOException {
        long start = System.nanoTime();
        Optional<Route> route = routeOf(exchange);
        int status = GatewayLog.NO_ANSWER;
        try {
            answer(exchange, route);
            status = exchange.getResponseCode();
        } finally {
            Duration time = Duration.ofNanos(System.nanoTime() - start);
            settings.log().request(route, status, time);
        }
        // Outside of the limit for requests: this can wait for the rest of a refused body.
        exchange.close();
    }

    private void answer(HttpExchange exchange, Optional<Route> route) throws IOException {
        if (!places.tryAcquire()) {
            Replies.unavailable(exchange);
            return;
        }
        try {
            if (route.isEmpty()) {
                Replies.routeRefused(exchange);
                return;
            }
            RequestClock clock = RequestClock.current();
            if (route.get().carriesFile()) {
                clock.stop();
            }
            Target target = targetOf(route.get()).orElseThrow();
            target.handle(route.get(), exchange, clock.watch(exchange.getRequestBody()));
        } finally {
            places.release();
        }
    }

    /** The text of the URI is the text of the request line. Java decodes only its parts. */
    private Optional<Route> routeOf(HttpExchange exchange) {
        if (exchange.getRequestHeaders().containsKey("Upgrade")) {
            return Optional.empty();
        }
        return Route.of(exchange.getRequestMethod(), exchange.getRequestURI().toString())
                .filter(route -> targetOf(route).isPresent());
    }

    private Optional<Target> targetOf(Route route) {
        return route == Route.AI ? settings.ai() : Optional.of(settings.jobs());
    }
}
