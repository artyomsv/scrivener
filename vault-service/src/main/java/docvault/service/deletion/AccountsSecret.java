package docvault.service.deletion;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * The secret of the client that deletes a login. It comes from a file, because each process of the
 * container can read the environment. Each use reads the file again, so nothing keeps the secret.
 */
@Singleton
public class AccountsSecret {

    /** As for the client of the login. A shorter one is mostly a cut copy. */
    private static final int SHORTEST = 32;

    private static final byte[] NOTHING = {};

    private final AccountsConfig config;

    @Inject
    AccountsSecret(AccountsConfig config) {
        this.config = config;
    }

    /** For the start check. False when the file is missing or holds no secret of the right form. */
    public boolean isValid() {
        byte[] found = read();
        Arrays.fill(found, (byte) 0);
        return found.length > 0;
    }

    /**
     * The caller overwrites the array after the use.
     *
     * @throws LoginDeletionException when the file is gone since the start, or not good now
     */
    byte[] bytes() {
        byte[] found = read();
        if (found.length == 0) {
            throw new IllegalStateException("the file has changed after the start check");
        }
        return found;
    }

    /** Empty when the file does not hold a good secret. */
    private byte[] read() {
        byte[] file;
        try {
            file = Files.readAllBytes(config.secretFile());
        } catch (IOException _) {
            return NOTHING;
        }
        int end = file.length;
        while (end > 0 && (file[end - 1] == '\n' || file[end - 1] == '\r')) {
            end--;
        }
        byte[] found = isGood(file, end) ? Arrays.copyOf(file, end) : NOTHING;
        Arrays.fill(file, (byte) 0);
        return found;
    }

    /** A space or a line break in the middle is a mistake of a copy. */
    private static boolean isGood(byte[] file, int end) {
        for (int place = 0; place < end; place++) {
            if (file[place] <= ' ' || file[place] == 0x7F) {
                return false;
            }
        }
        return end >= SHORTEST;
    }
}
