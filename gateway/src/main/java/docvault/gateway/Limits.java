package docvault.gateway;

import java.time.Duration;

// Copied from artyomsv/code-spire, commit 992eb3a85c14779ce81e61636064776f7db4d022, and changed:
// spire-model-proxy/src/main/java/dev/codespire/modelproxy/Limits.java, licence FSL-1.1-ALv2.
/**
 * The limits that our code enforces (docs/spec/04, section 19.7). {@link ServerLimits} has those of
 * the JDK server.
 *
 * @param requests at the same time; one more gets 503
 * @param requestTime from the first byte of a request to the last one, without files
 * @param callTime from the first byte of a request to the end of its answer, for each route
 */
record Limits(int requests, Duration requestTime, Duration callTime) {

    static final Limits PRODUCTION = new Limits(4, Duration.ofSeconds(60), Duration.ofMinutes(10));
}
