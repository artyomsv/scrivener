package docvault.gateway;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * The start values that are not secret (docs/spec/04, section 22). Each one is required, and an
 * unknown one stops the start. The first name of the AI route makes this the gateway of a unit B,
 * and then all names of {@link AiStart} are required.
 *
 * @param ai empty in a unit A
 */
record StartValues(
        URI jobOrigin,
        List<Certificate> jobCa,
        Subnet listenSubnet,
        Source source,
        Duration endAfter,
        Optional<AiStart> ai) {

    /** Where the secrets come from: standard input on Docker, files on Kubernetes. */
    enum Source {
        STDIN,
        FILES
    }

    static final String JOB_ORIGIN = "DOCVAULT_GATEWAY_JOB_ORIGIN";
    static final String JOB_CA = "DOCVAULT_GATEWAY_JOB_CA";
    static final String LISTEN_SUBNET = "DOCVAULT_GATEWAY_LISTEN_SUBNET";
    static final String START = "DOCVAULT_GATEWAY_START";
    static final String END_AFTER = "DOCVAULT_GATEWAY_END_AFTER";

    private static final String PREFIX = "DOCVAULT_";
    private static final Set<String> NAMES =
            Set.of(JOB_ORIGIN, JOB_CA, LISTEN_SUBNET, START, END_AFTER);

    static StartValues read(Map<String, String> environment) throws StartRefusedException {
        boolean withAi = environment.keySet().stream().anyMatch(AiStart.NAMES::contains);
        Set<String> names = new TreeSet<>(NAMES);
        if (withAi) {
            names.addAll(AiStart.NAMES);
        }
        for (String name : new TreeSet<>(environment.keySet())) {
            if (name.startsWith(PREFIX) && !names.contains(name)) {
                throw new StartRefusedException(name);
            }
        }
        for (String name : names) {
            if (environment.getOrDefault(name, "").isBlank()) {
                throw new StartRefusedException(name);
            }
        }
        return new StartValues(
                origin(JOB_ORIGIN, environment.get(JOB_ORIGIN)),
                certificates(environment.get(JOB_CA)),
                subnet(environment.get(LISTEN_SUBNET)),
                source(environment.get(START)),
                endAfter(environment.get(END_AFTER)),
                withAi ? Optional.of(AiStart.read(environment)) : Optional.empty());
    }

    /** Only "https://host" or "https://host:port", so the path of a request comes only from us. */
    static URI origin(String name, String text) throws StartRefusedException {
        if (!text.matches("https://[A-Za-z0-9.-]+(?::[0-9]{1,5})?")) {
            throw new StartRefusedException(name);
        }
        URI origin = URI.create(text);
        // The host is missing when Java cannot read it, for example "a..b".
        if (origin.getHost() == null) {
            throw new StartRefusedException(name);
        }
        return origin;
    }

    private static List<Certificate> certificates(String pem) throws StartRefusedException {
        try {
            byte[] bytes = pem.getBytes(StandardCharsets.UTF_8);
            List<Certificate> certificates =
                    List.copyOf(
                            CertificateFactory.getInstance("X.509")
                                    .generateCertificates(new ByteArrayInputStream(bytes)));
            if (!certificates.isEmpty()) {
                return certificates;
            }
        } catch (CertificateException e) {
            // Refused below, as an empty list.
        }
        throw new StartRefusedException(JOB_CA);
    }

    private static Subnet subnet(String text) throws StartRefusedException {
        try {
            return Subnet.parse(text);
        } catch (IllegalArgumentException e) {
            throw new StartRefusedException(LISTEN_SUBNET);
        }
    }

    private static Source source(String text) throws StartRefusedException {
        return switch (text) {
            case "STDIN" -> Source.STDIN;
            case "FILES" -> Source.FILES;
            default -> throw new StartRefusedException(START);
        };
    }

    /** Whole seconds, at most one day. */
    private static Duration endAfter(String text) throws StartRefusedException {
        if (!text.matches("[1-9][0-9]{0,4}")
                || Integer.parseInt(text) > Duration.ofDays(1).toSeconds()) {
            throw new StartRefusedException(END_AFTER);
        }
        return Duration.ofSeconds(Integer.parseInt(text));
    }
}
