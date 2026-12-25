package docvault.gateway;

import docvault.gateway.StartValues.Source;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * The program: reads the start values, sets its own end, and listens in the network of its unit.
 */
public final class Gateway {

    static final int PORT = 8443;

    /** Exit codes. All else is a fault of the program. */
    static final int START_REFUSED = 2;

    static final int TIME_OVER = 3;

    private static final Path START_FILES = Path.of("/run/docvault/unit");

    private Gateway() {}

    public static void main(String[] args) {
        GatewayLog log = GatewayLog.standardOutput();
        // Without this, Java writes the message of the exception to the log.
        Thread.setDefaultUncaughtExceptionHandler((thread, fault) -> log.fault());
        try {
            StartValues values = StartValues.read(System.getenv());
            // Before the secrets: a runner that dies now never sends them.
            OwnEnd.after(values.endAfter(), () -> Runtime.getRuntime().halt(TIME_OVER));
            start(values, log);
        } catch (StartRefusedException refused) {
            log.startRefused(refused.value());
            System.exit(START_REFUSED);
        }
    }

    private static void start(StartValues values, GatewayLog log) throws StartRefusedException {
        StartSecrets secrets =
                values.source() == Source.STDIN
                        ? StartSecrets.fromText(System.in)
                        : StartSecrets.fromFiles(START_FILES);
        try {
            InetAddress address = values.listenSubnet().ownAddress(ownAddresses());
            GatewayServer.start(
                    new GatewayServer.Settings(
                            new InetSocketAddress(address, PORT),
                            secrets.serverTls(),
                            new JobTarget(values.jobOrigin(), values.jobCa(), secrets.jobToken()),
                            // Always a unit A until the gateway can call a provider.
                            Optional.empty(),
                            Limits.PRODUCTION,
                            log));
        } catch (IOException e) {
            throw new StartRefusedException(StartRefusedException.LISTEN_ADDRESS);
        }
        log.report(AiCounters.NONE);
        log.listening();
    }

    private static List<InetAddress> ownAddresses() throws IOException {
        return NetworkInterface.networkInterfaces()
                .flatMap(NetworkInterface::inetAddresses)
                .toList();
    }
}
