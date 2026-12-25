package docvault.service.account;

import io.quarkus.arc.Unremovable;
import io.quarkus.credentials.CredentialsProvider;
import io.quarkus.runtime.configuration.ConfigurationException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;

/**
 * Gives the secret of our client to Quarkus. It comes from a file, because each process of the
 * container can read the environment. Quarkus asks at the start, so a fault stops the start.
 */
@ApplicationScoped
@Named("login-secret")
@Unremovable
public class LoginSecret implements CredentialsProvider {

    /** Quarkus makes the key of the login cookie from the secret, and it wants this length. */
    private static final int SHORTEST = 32;

    private final LoginConfig config;

    @Inject
    LoginSecret(LoginConfig config) {
        this.config = config;
    }

    /** The messages have no value and no path. */
    @Override
    public Map<String, String> getCredentials(String name) {
        String secret;
        try {
            secret = Files.readString(config.secretFile()).strip();
        } catch (IOException _) {
            throw new ConfigurationException("Nobody can read docvault.login.secret-file");
        }
        if (secret.length() < SHORTEST) {
            throw new ConfigurationException("docvault.login.secret-file is too short");
        }
        return Map.of("secret", secret);
    }
}
