package docvault.sandbox;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class UnitSecretsTest {

    private final char[] token = "CANARY-token".toCharArray();
    private final byte[] keyStore = {1, 2, 3};
    private final char[] password = "CANARY-password".toCharArray();
    private final UnitSecrets secrets = new UnitSecrets(token, keyStore, password);

    @Test
    void itShowsOnlyNames() {
        assertEquals("UnitSecrets[jobToken, keyStore, keyStorePassword]", secrets.toString());
    }

    @Test
    void itGivesOutTheValues() {
        assertFalse(secrets.isCleared());
        assertArrayEquals("CANARY-token".toCharArray(), secrets.jobToken());
        assertArrayEquals(new byte[] {1, 2, 3}, secrets.keyStore());
        assertArrayEquals("CANARY-password".toCharArray(), secrets.keyStorePassword());
    }

    /** The arrays of the maker are the same ones, so nothing is left there. */
    @Test
    void clearOverwritesAllValues() {
        secrets.clear();
        secrets.clear();

        assertTrue(secrets.isCleared());
        assertArrayEquals(new char["CANARY-token".length()], token);
        assertArrayEquals(new byte[3], keyStore);
        assertArrayEquals(new char["CANARY-password".length()], password);
    }

    @Test
    void nobodyGetsAClearedValue() {
        secrets.clear();

        assertThrows(IllegalStateException.class, secrets::jobToken);
        assertThrows(IllegalStateException.class, secrets::keyStore);
        assertThrows(IllegalStateException.class, secrets::keyStorePassword);
    }
}
