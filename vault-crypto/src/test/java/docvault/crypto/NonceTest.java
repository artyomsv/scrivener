package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** T-CRY-08: 100,000 locks with one key have no equal nonce. */
@Covers("NFR-06")
class NonceTest {

    private static final int LOCKS = 100_000;

    @Test
    void eachLockHasItsOwnNonce() {
        Suite1 suite = new Suite1();
        LockContext context =
                new LockContext.Content(
                        Vectors.VAULT, "upload", Vectors.RECORD, ContentPart.CONTENT, 1);
        byte[] content = new byte[0];
        Set<String> nonces = new HashSet<>();
        try (KeyBytes key = KeyBytes.random()) {
            for (int number = 0; number < LOCKS; number++) {
                byte[] envelope = suite.lock(key, content, context);
                nonces.add(Vectors.HEX.formatHex(envelope, 2, 14));
            }
        }

        assertEquals(LOCKS, nonces.size());
    }
}
