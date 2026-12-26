package docvault.gateway;

import docvault.job.contract.JobLimits;
import java.util.Map;

// Copied from artyomsv/code-spire, commit 992eb3a85c14779ce81e61636064776f7db4d022, and changed:
// spire-model-proxy/src/main/java/dev/codespire/modelproxy/ServerLimits.java, FSL-1.1-ALv2.
/**
 * The limits that the JDK server enforces (docs/spec/04, section 19.7). It reads them once, when
 * the first server is made. The two times are in seconds: the first is the one of a file, because
 * {@link RequestClock} is stricter for the other requests, and the second is longer than the time
 * of the AI provider ({@link JobLimits#AI_TIMEOUT}). The header size counts 32 bytes more for each
 * header.
 *
 * <p>{@code nodelay} is no limit. Without it, up to 58 of 100 early refusals were lost. Probably
 * a small answer waits in this computer until the sandbox has confirmed what was sent before it, and
 * the gateway closes the connection in this time.
 */
final class ServerLimits {

    static final Map<String, String> PRODUCTION =
            Map.of(
                    "sun.net.httpserver.maxReqTime", "300",
                    "sun.net.httpserver.maxRspTime", "360",
                    "jdk.httpserver.maxConnections", "16",
                    "sun.net.httpserver.maxReqHeaderSize", String.valueOf(16 * 1024),
                    "sun.net.httpserver.nodelay", "true");

    private ServerLimits() {}

    /** Keeps a value that is already set, so that a test does not wait for five minutes. */
    static void apply() {
        PRODUCTION.forEach((name, value) -> {
            if (System.getProperty(name) == null) {
                System.setProperty(name, value);
            }
        });
    }
}
