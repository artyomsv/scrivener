package docvault.service.job;

import docvault.service.web.Refusal;
import docvault.service.web.RequestLog;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.tls.TlsConfiguration;
import io.quarkus.tls.TlsConfigurationRegistry;
import io.quarkus.tls.runtime.config.TlsConfigUtils;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerOptions;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Opens the internal port for the runner and the gateways (docs/spec/04, section 6). It uses the
 * Vert.x instance and the certificate of Quarkus, but not its router.
 */
@Singleton
class InternalListener {

    /** The name in application.yml. The internal CA signs this certificate. */
    private static final String CERTIFICATE = "service";

    /** Of a connection on which nothing comes and nothing goes. */
    private static final int IDLE_SECONDS = 60;

    private final Vertx vertx;
    private final TlsConfigurationRegistry certificates;
    private final RequestLog log;
    private final JobsConfig config;
    private InternalServer server;

    @Inject
    InternalListener(
            Vertx vertx, TlsConfigurationRegistry certificates, RequestLog log, JobsConfig config) {
        this.vertx = vertx;
        this.certificates = certificates;
        this.log = log;
        this.config = config;
    }

    /** The start checks come first, because they have a higher priority. */
    void start(@Observes StartupEvent event) {
        server =
                InternalServer.start(
                        new InternalServer.Parts(
                                vertx,
                                options(certificates, config.port()),
                                log,
                                // Nobody can prove who they are yet.
                                call -> {
                                    throw new Refusal(call.route().caller().refusal());
                                },
                                Map.of()));
    }

    void stop(@Observes ShutdownEvent event) {
        if (server != null) {
            server.close();
        }
    }

    /** There is no way without the certificate: a missing one stops the start. */
    static HttpServerOptions options(TlsConfigurationRegistry certificates, int port) {
        TlsConfiguration certificate = certificates.get(CERTIFICATE).orElseThrow();
        HttpServerOptions options = new HttpServerOptions();
        TlsConfigUtils.configure(options, certificate);
        // Only HTTP/1.1: a refused body ends its own connection and no other request.
        return options.setPort(port)
                .setUseAlpn(false)
                .setIdleTimeout(IDLE_SECONDS)
                .setIdleTimeoutUnit(TimeUnit.SECONDS);
    }
}
