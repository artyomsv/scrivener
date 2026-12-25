package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The key pair of an unlock method (part 01, section 3). */
class SealKeyPairTest {

    private final Suite1 suite = new Suite1();

    @Test
    void theUnlockKeyGivesTheKeyPairOfTheSpecification() {
        try (SealKeyPair pair = methodKeyPair(Vectors.VAULT, Vectors.METHOD)) {
            assertArrayEquals(Vectors.value("V3b", "output"), pair.privateKey().copy());
            assertArrayEquals(Vectors.value("V3c", "output"), pair.publicKey());
        }
    }

    @Test
    void anotherVaultOrMethodGivesAnotherKeyPair() {
        byte[] publicKey = Vectors.value("V3c", "output");
        try (SealKeyPair otherVault = methodKeyPair(Vectors.RECORD, Vectors.METHOD);
                SealKeyPair otherMethod = methodKeyPair(Vectors.VAULT, Vectors.RECORD)) {
            assertFalse(Arrays.equals(publicKey, otherVault.publicKey()));
            assertFalse(Arrays.equals(publicKey, otherMethod.publicKey()));
        }
    }

    @Test
    void tinkAcceptsTheKeyPair() throws GeneralSecurityException {
        try (SealKeyPair pair = methodKeyPair(Vectors.VAULT, Vectors.METHOD)) {
            assertArrayEquals(
                    pair.publicKey(),
                    Hpke.imported(pair).getPublicKey().getPublicKeyBytes().toByteArray());
        }
    }

    @Test
    void thePublicKeyOfAnotherPairIsRefused() {
        try (SealKeyPair pair = methodKeyPair(Vectors.VAULT, Vectors.METHOD);
                SealKeyPair other = methodKeyPair(Vectors.VAULT, Vectors.RECORD);
                SealKeyPair mixed = new SealKeyPair(pair.privateKey(), other.publicKey())) {
            assertThrows(GeneralSecurityException.class, () -> Hpke.imported(mixed));
        }
    }

    @Test
    void closeOverwritesThePrivateKey() {
        SealKeyPair pair = methodKeyPair(Vectors.VAULT, Vectors.METHOD);
        KeyBytes privateKey = pair.privateKey();
        pair.close();

        assertThrows(IllegalStateException.class, privateKey::copy);
    }

    @Test
    void aChangeOfThePublicKeyOutsideDoesNotChangeThePair() {
        try (SealKeyPair pair = methodKeyPair(Vectors.VAULT, Vectors.METHOD)) {
            Arrays.fill(pair.publicKey(), (byte) 0);

            assertArrayEquals(Vectors.value("V3c", "output"), pair.publicKey());
        }
    }

    @Test
    void theTextShowsNoKey() {
        try (SealKeyPair pair = methodKeyPair(Vectors.VAULT, Vectors.METHOD)) {
            assertEquals("SealKeyPair[32]", pair.toString());
        }
    }

    private SealKeyPair methodKeyPair(UUID vaultId, UUID methodId) {
        try (KeyBytes unlockKey = KeyBytes.copyOf(Vectors.value("V3a", "input"))) {
            return suite.methodKeyPair(unlockKey, vaultId, methodId);
        }
    }
}
