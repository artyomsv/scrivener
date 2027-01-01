package docvault.service.web;

import io.quarkus.tls.TlsConfigurationRegistry;
import io.quarkus.tls.runtime.config.TlsConfigUtils;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerOptions;
import io.vertx.ext.web.Router;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.net.Socket;
import java.util.concurrent.TimeUnit;

/**
 * A second server with the router and the certificate of the public port. A test can stop it, and
 * the timers of LateClose wait for the test.
 */
@Singleton
class PublicCopy {

    /** Longer than any test holds the timers. */
    private static final int WAIT = 90_000;

    private final Vertx vertx;
    private final TlsConfigurationRegistry certificates;
    private final Router router;
    private final TestApi api = new TestApi();
    private HeldTimers timers;
    private HttpServer server;

    @Inject
    PublicCopy(Vertx vertx, TlsConfigurationRegistry certificates, Router router) {
        this.vertx = vertx;
        this.certificates = certificates;
        this.router = router;
    }

    void start() {
        timers = new HeldTimers(vertx);
        HttpServerOptions options = new HttpServerOptions().setPort(0);
        TlsConfigUtils.configure(options, certificates.get("service").orElseThrow());
        Router outer = Router.router(timers.vertx());
        outer.route().handler(router::handleContext);
        server = vertx.createHttpServer(options).requestHandler(outer);
        await(server.listen());
    }

    /** A second call does nothing. */
    void stop() {
        await(server.close());
    }

    HeldTimers timers() {
        return timers;
    }

    Socket open() throws IOException {
        Socket socket =
                api.client()
                        .sslContext()
                        .getSocketFactory()
                        .createSocket("localhost", server.actualPort());
        socket.setSoTimeout(WAIT);
        return socket;
    }

    private static void await(Future<?> future) {
        future.toCompletionStage().toCompletableFuture().orTimeout(20, TimeUnit.SECONDS).join();
    }
}
