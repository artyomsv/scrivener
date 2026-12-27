package docvault.service.deletion;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Optional;

/**
 * The secret of the client that deletes a login. It comes from a file, because each process of the
 * container can read the environment.
 */
@Singleton
public class AccountsSecret {

    /** As for the client of the login. A shorter one is mostly a cut copy. */
    private static final int SHORTEST = 32;

    private final AccountsConfig config;
    private String secret;

    @Inject
    AccountsSecret(AccountsConfig config) {
        this.config = config;
    }

    /** For the start check. False when the file is missing or holds no secret of the right form. */
    public boolean load() {
        Optional<String> found = read();
        secret = found.orElse(null);
        return found.isPresent();
    }

    String text() {
        if (secret == null) {
            throw new IllegalStateException("the start check has not read the secret");
        }
        return secret;
    }

    private Optional<String> read() {
        try {
            return Optional.of(Files.readString(config.secretFile()).strip())
                    .filter(AccountsSecret::isValid);
        } catch (IOException _) {
            return Optional.empty();
        }
    }

    /** A space or a line break in the middle is a mistake of a copy. */
    private static boolean isValid(String text) {
        return text.length() >= SHORTEST
                && text.chars().allMatch(letter -> letter > ' ' && letter < 0x7F);
    }
}
