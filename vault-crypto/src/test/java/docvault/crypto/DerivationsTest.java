package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The derivations give the values of part 01, section 21.2. */
class DerivationsTest {

    @ParameterizedTest
    @CsvSource({"V1, VAULT_CODE", "V2, RECOVERY_KEY"})
    void theUnlockKey(String id, String kind) {
        byte[] secret = Vectors.value(id, "input");

        assertArrayEquals(Vectors.value(id, "output"), unlockKey(secret, Vectors.VAULT, kind));
    }

    @Test
    void theInputOfTheMethodKeyPair() {
        try (KeyBytes unlockKey = KeyBytes.copyOf(Vectors.value("V3a", "input"));
                KeyBytes input =
                        Derivations.methodKeyPairInput(unlockKey, Vectors.VAULT, Vectors.METHOD)) {
            assertArrayEquals(Vectors.value("V3a", "output"), input.copy());
        }
    }

    /** The specification names no value of this key, but the check value V7 that it gives. */
    @Test
    void theKeyOfTheMethodList() throws GeneralSecurityException {
        try (KeyBytes vaultKey = KeyBytes.copyOf(Vectors.value("V7", "input"));
                KeyBytes key = Derivations.methodListKey(vaultKey, Vectors.VAULT, 1)) {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.copy(), "HmacSHA256"));

            assertArrayEquals(
                    Vectors.value("V7", "output"), mac.doFinal(Vectors.encoding("V7-message")));
        }
    }

    @Test
    void theLookupIdAndTheSessionLockKeyAreDifferent() {
        try (KeyBytes secret = KeyBytes.copyOf(Vectors.value("V8a", "input"))) {
            byte[] lookupId = new Suite1().sessionLookupId(secret);
            try (KeyBytes lockKey = new Suite1().sessionLockKey(secret)) {
                assertArrayEquals(Vectors.value("V8a", "output"), lookupId);
                assertArrayEquals(Vectors.value("V8b", "output"), lockKey.copy());
                assertFalse(Arrays.equals(lookupId, lockKey.copy()));
            }
        }
    }

    /** The product makes this key only in the browser. */
    private static byte[] unlockKey(byte[] secret, UUID vaultId, String kind) {
        return Hkdf.derive(secret, Encoding.of(Label.UNLOCK_KEY).id(vaultId).text(kind).toBytes());
    }
}
