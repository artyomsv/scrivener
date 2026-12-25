package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Seals and opens the packet of a job (part 01, section 18). */
@Covers("NFR-06")
class JobPacketTest {

    private static final int MAX_PACKET = 4 * 1024 * 1024;

    private static final SealContext.JobPacket PACKET =
            new SealContext.JobPacket(Vectors.VAULT, Vectors.JOB, 1, "");

    private static final SealContext.JobPacket WITH_POD =
            new SealContext.JobPacket(Vectors.VAULT, Vectors.JOB, 1, "TEST-pod");

    private final Suite1 suite = new Suite1();

    @Test
    void theContextWritesTheInfoOfTheSpecification() {
        assertArrayEquals(Vectors.encoding("E1"), SealInfo.of(PACKET));
        assertArrayEquals(Vectors.encoding("E8"), SealInfo.of(WITH_POD));
    }

    @Test
    void opensThePacketOfTheSpecification() throws NotOpened {
        try (SealKeyPair pair = pairOfTheSpecification()) {
            assertArrayEquals(Vectors.value("V13a", "output"), pair.publicKey());
            assertArrayEquals(
                    Vectors.value("V13b", "output"),
                    suite.unseal(pair, Vectors.value("V13b", "envelope"), PACKET));
        }
    }

    static Stream<SealContext> otherContexts() {
        return Stream.of(
                new SealContext.JobPacket(Vectors.RECORD, Vectors.JOB, 1, ""),
                new SealContext.JobPacket(Vectors.VAULT, Vectors.RECORD, 1, ""),
                new SealContext.JobPacket(Vectors.VAULT, Vectors.JOB, 2, ""),
                WITH_POD,
                new SealContext.Method(Vectors.VAULT, Vectors.JOB, 1));
    }

    @ParameterizedTest
    @MethodSource("otherContexts")
    void anotherVaultJobAttemptPodOrLabelIsNotOpened(SealContext context) {
        try (SealKeyPair pair = pairOfTheSpecification()) {
            assertNotOpened(pair, Vectors.value("V13b", "envelope"), context);
        }
    }

    @Test
    void eachAttemptHasANewKeyPairThatOpensOnlyItsOwnPacket() throws NotOpened {
        byte[] content = Vectors.value("V13b", "output");
        try (SealKeyPair pair = suite.newJobKeyPair();
                SealKeyPair next = suite.newJobKeyPair()) {
            byte[] envelope = suite.seal(pair.publicKey(), content, PACKET);

            assertFalse(Arrays.equals(pair.publicKey(), next.publicKey()));
            assertFalse(pair.privateKey().isSameAs(next.privateKey()));
            assertArrayEquals(content, suite.unseal(pair, envelope, PACKET));
            assertNotOpened(next, envelope, PACKET);
        }
    }

    @Test
    void tinkAcceptsANewKeyPair() throws GeneralSecurityException {
        try (SealKeyPair pair = suite.newJobKeyPair()) {
            assertArrayEquals(
                    pair.publicKey(),
                    Hpke.imported(pair).getPublicKey().getPublicKeyBytes().toByteArray());
        }
    }

    @Test
    void aPacketHasMax4MiB() throws NotOpened {
        byte[] largest = new byte[MAX_PACKET];
        byte[] tooLarge = new byte[MAX_PACKET + 1];
        try (SealKeyPair pair = suite.newJobKeyPair()) {
            byte[] publicKey = pair.publicKey();
            byte[] envelope = suite.seal(publicKey, largest, PACKET);

            assertEquals(MAX_PACKET + 50, envelope.length);
            assertArrayEquals(largest, suite.unseal(pair, envelope, PACKET));
            assertThrows(
                    IllegalArgumentException.class, () -> suite.seal(publicKey, tooLarge, PACKET));
            assertNotOpened(pair, sealedWithoutLimit(publicKey, tooLarge), PACKET);
        }
    }

    /** Good in all but its size. */
    private static byte[] sealedWithoutLimit(byte[] publicKey, byte[] content) {
        return Streams.join(new byte[] {1, 1}, Hpke.seal(publicKey, content, SealInfo.of(PACKET)));
    }

    @Test
    void theTextOfANewKeyPairShowsNoKey() {
        try (SealKeyPair pair = suite.newJobKeyPair()) {
            assertEquals("SealKeyPair[32]", pair.toString());
        }
    }

    private void assertNotOpened(SealKeyPair pair, byte[] envelope, SealContext context) {
        NotOpened refusal =
                assertThrows(NotOpened.class, () -> suite.unseal(pair, envelope, context));
        assertEquals(NotOpened.Reason.NOT_OPENED, refusal.reason());
    }

    private static SealKeyPair pairOfTheSpecification() {
        KeyBytes privateKey = KeyBytes.copyOf(Vectors.value("V13a", "input"));
        return new SealKeyPair(privateKey, Hpke.publicKey(privateKey));
    }
}
