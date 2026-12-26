package docvault.service.ops;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.eclipse.microprofile.config.Config;

/** Reads the values that the start checks 1, 2 and 11 look at. It decides nothing. */
final class StartConfig {

    private static final Pattern LOGIN = Pattern.compile("QUARKUS_OIDC_.+");
    private static final Pattern SECURE_COOKIE =
            Pattern.compile("QUARKUS_OIDC_(?:.+_)?AUTHENTICATION_COOKIE_FORCE_SECURE");
    private static final Pattern LOG_LEVEL = Pattern.compile("QUARKUS_LOG_(?:CATEGORY_.+_)?LEVEL");

    private final Config config;

    StartConfig(Config config) {
        this.config = config;
    }

    /** An empty text when it is missing. */
    String origin() {
        return config.getOptionalValue("docvault.public-origin", String.class).orElse("");
    }

    List<String> trustedProxies() {
        return config.getOptionalValues("quarkus.http.proxy.trusted-proxies", String.class)
                .orElse(List.of());
    }

    /** L07. Empty for the default. */
    Optional<Duration> deletionWait() {
        return config.getOptionalValue("docvault.retention.deletion-wait", Duration.class);
    }

    /** The login with Keycloak cannot work without a key of this group. */
    boolean hasLogin() {
        return names(LOGIN).findAny().isPresent();
    }

    List<String> secureCookies() {
        return values(SECURE_COOKIE);
    }

    /** The level of the root and of each category that has its own. */
    List<String> logLevels() {
        return values(LOG_LEVEL);
    }

    private List<String> values(Pattern form) {
        return names(form)
                .flatMap(name -> config.getOptionalValue(name, String.class).stream())
                .toList();
    }

    /** Compares the form of the environment, so each spelling of a key is found. */
    private Stream<String> names(Pattern form) {
        return StreamSupport.stream(config.getPropertyNames().spliterator(), false)
                .filter(name -> form.matcher(Features.environmentForm(name)).matches());
    }
}
