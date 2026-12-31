package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Start check 21 (docs/spec/09, section 13). */
@Covers("FR-16")
class AccountsSecretTest {

    private static final String SHORTEST = "TEST-0123456789abcdef0123456789a";

    @TempDir Path folder;

    @ParameterizedTest
    @ValueSource(strings = {"", "\n", "\r\n"})
    void theSecretIsReadWithoutTheEndOfTheLine(String end) throws IOException {
        AccountsSecret secret = of(SHORTEST + end);

        assertTrue(secret.isValid());
        assertEquals(SHORTEST, new String(secret.bytes(), StandardCharsets.US_ASCII));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "TEST-0123456789abcdef0123456789",
                "TEST-0123456789abcdef 0123456789abcdef",
                "TEST-0123456789abcdef\n0123456789abcdef"
            })
    void aShortSecretAndABadCopyAreRefused(String text) throws IOException {
        AccountsSecret secret = of(text);

        assertFalse(secret.isValid());
        assertHasACode(secret);
    }

    /** So the task of the deletion waits with a code, as for each other fault. */
    @Test
    void aFileThatIsGoneAfterTheStartHasACode() throws IOException {
        AccountsSecret secret = of(SHORTEST);
        assertTrue(secret.isValid());

        Files.delete(folder.resolve("TEST-secret"));

        assertHasACode(secret);
    }

    @Test
    void aMissingFileIsRefused() {
        Path nothing = folder.resolve("TEST-nothing");

        assertFalse(new AccountsSecret(() -> nothing).isValid());
    }

    private static void assertHasACode(AccountsSecret secret) {
        LoginDeletionException refused = assertThrows(LoginDeletionException.class, secret::bytes);
        assertEquals("secret_not_valid", refused.fault().toString());
    }

    private AccountsSecret of(String text) throws IOException {
        Path file = Files.writeString(folder.resolve("TEST-secret"), text);
        return new AccountsSecret(() -> file);
    }
}
