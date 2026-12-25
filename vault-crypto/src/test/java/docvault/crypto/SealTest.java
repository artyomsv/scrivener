package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Seals and opens the vault key for an unlock method (part 01, section 5). */
class SealTest {

    private static final SealContext.Method METHOD =
            new SealContext.Method(Vectors.VAULT, Vectors.METHOD, 1);

    private final Suite1 suite = new Suite1();

    @Test
    void theContextWritesTheInfoOfTheSpecification() {
        assertArrayEquals(Vectors.encoding("V4"), SealInfo.of(METHOD));
    }

    @Test
    void opensTheSealedVaultKeyOfTheSpecification() throws NotOpened {
        try (SealKeyPair pair = pairOfTheSpecification()) {
            assertArrayEquals(
                    Vectors.value("V4", "output"),
                    suite.unseal(pair, Vectors.value("V4", "envelope"), METHOD));
        }
    }

    @Test
    void aSealedVaultKeyHas82BytesAndOpensAgain() throws NotOpened {
        byte[] vaultKey = Samples.counting(0x40, 32);
        try (SealKeyPair pair = pairOfTheSpecification()) {
            byte[] envelope = suite.seal(pair.publicKey(), vaultKey, METHOD);

            assertEquals(82, envelope.length);
            assertEquals(1, envelope[0]);
            assertEquals(1, envelope[1]);
            assertArrayEquals(vaultKey, suite.unseal(pair, envelope, METHOD));
        }
    }

    static Stream<SealContext> otherContexts() {
        return Stream.of(
                new SealContext.Method(Vectors.RECORD, Vectors.METHOD, 1),
                new SealContext.Method(Vectors.VAULT, Vectors.RECORD, 1),
                new SealContext.Method(Vectors.VAULT, Vectors.METHOD, 2));
    }

    @ParameterizedTest
    @MethodSource("otherContexts")
    void anotherVaultMethodOrEpochIsNotOpened(SealContext context) {
        assertEquals(
                NotOpened.Reason.NOT_OPENED, reasonOf(Vectors.value("V4", "envelope"), context));
    }

    /** Place 2 is the first byte of the encapsulated key and place 34 the first of the content. */
    @ParameterizedTest
    @CsvSource({
        "0, UNKNOWN_FORMAT",
        "1, UNKNOWN_FORMAT",
        "2, NOT_OPENED",
        "34, NOT_OPENED",
        "81, NOT_OPENED"
    })
    void aChangedByteStopsTheOpening(int place, NotOpened.Reason reason) {
        byte[] envelope = Vectors.value("V4", "envelope");
        envelope[place]++;

        assertEquals(reason, reasonOf(envelope, METHOD));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 33, 34, 49, 50, 81, 83})
    void anotherSizeIsNotOpened(int size) {
        byte[] envelope = Arrays.copyOf(Vectors.value("V4", "envelope"), size);

        assertEquals(NotOpened.Reason.NOT_OPENED, reasonOf(envelope, METHOD));
    }

    /** With this key, each private key gives the same shared secret. */
    @Test
    void anEncapsulatedKeyOfZerosIsNotOpened() {
        byte[] envelope = Vectors.value("V4", "envelope");
        Arrays.fill(envelope, 2, 34, (byte) 0);

        assertEquals(NotOpened.Reason.NOT_OPENED, reasonOf(envelope, METHOD));
    }

    @Test
    void anotherKeyPairIsNotOpened() {
        try (KeyBytes input = KeyBytes.random();
                SealKeyPair other = DeriveKeyPair.of(input)) {
            byte[] envelope = Vectors.value("V4", "envelope");

            NotOpened refusal =
                    assertThrows(NotOpened.class, () -> suite.unseal(other, envelope, METHOD));
            assertEquals(NotOpened.Reason.NOT_OPENED, refusal.reason());
        }
    }

    @Test
    void twoSealsOfOneValueHaveDifferentEncapsulatedKeys() {
        byte[] publicKey = Vectors.value("V3c", "output");
        byte[] first = suite.seal(publicKey, new byte[32], METHOD);
        byte[] second = suite.seal(publicKey, new byte[32], METHOD);

        assertFalse(
                Arrays.equals(Arrays.copyOfRange(first, 2, 34), Arrays.copyOfRange(second, 2, 34)));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 31, 33, 64})
    void aPublicKeyHas32Bytes(int size) {
        byte[] publicKey = Samples.counting(1, size);

        assertThrows(
                IllegalArgumentException.class, () -> suite.seal(publicKey, new byte[32], METHOD));
    }

    /** Points of a small order: 0, 1, and 0 written as the prime of the curve. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "0000000000000000000000000000000000000000000000000000000000000000",
                "0100000000000000000000000000000000000000000000000000000000000000",
                "edffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff7f"
            })
    void aPublicKeyThatTinkRefusesIsRefused(String publicKey) {
        byte[] weak = Vectors.HEX.parseHex(publicKey);

        assertThrows(IllegalArgumentException.class, () -> suite.seal(weak, new byte[32], METHOD));
    }

    @Test
    void aClosedPairOpensNothing() {
        SealKeyPair closed = pairOfTheSpecification();
        closed.close();

        assertThrows(
                IllegalStateException.class,
                () -> suite.unseal(closed, Vectors.value("V4", "envelope"), METHOD));
    }

    private NotOpened.Reason reasonOf(byte[] envelope, SealContext context) {
        try (SealKeyPair pair = pairOfTheSpecification()) {
            NotOpened refusal =
                    assertThrows(NotOpened.class, () -> suite.unseal(pair, envelope, context));
            assertEquals(refusal.reason().name(), refusal.getMessage());
            return refusal.reason();
        }
    }

    private SealKeyPair pairOfTheSpecification() {
        try (KeyBytes unlockKey = KeyBytes.copyOf(Vectors.value("V3a", "input"))) {
            return suite.methodKeyPair(unlockKey, Vectors.VAULT, Vectors.METHOD);
        }
    }
}
