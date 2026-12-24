package docvault.gateway;

import java.util.Map;

// Copied from artyomsv/code-spire, commit 992eb3a85c14779ce81e61636064776f7db4d022, and changed:
// spire-model-proxy/src/main/java/dev/codespire/modelproxy/ServerLimits.java, FSL-1.1-ALv2.
/**
 * The limits that the JDK server enforces (docs/spec/04, section 19.7). It reads them once, when
 * the first server is made. The two times are in seconds and are those of a file; {@link
 * RequestClock} is stricter for the other requests. The header size counts 32 bytes more for each
 * header.
 */
final class ServerLimits {

    static final Map<String, String> PRODUCTION =
            Map.of(
                    "sun.net.httpserver.maxReqTime", "300",
                    "sun.net.httpserver.maxRspTime", "300",
                    "jdk.httpserver.maxConnections", "16",
                    "sun.net.httpserver.maxReqHeaderSize", String.valueOf(16 * 1024));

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
