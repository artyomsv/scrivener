package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * T-CRY-04: a value opens only with the same values of its context. The test reads the records and
 * their fields from the code. So a new record or a new field needs no change here.
 */
@Covers("NFR-06")
class BoundFieldsTest {

    private static final byte[] CONTENT = Samples.counting(0x40, 32);

    private final Suite1 suite = new Suite1();

    /** Only for the planted fault. It has a field of each type that a context has. */
    private record Planted(UUID id, String text, int number, Instant time, ContentPart part) {}

    /** One way to open a value. */
    private interface Opening {
        byte[] open() throws NotOpened;
    }

    static Stream<Class<?>> lockContexts() {
        return Arrays.stream(LockContext.class.getPermittedSubclasses());
    }

    static Stream<Class<?>> sealContexts() {
        return Arrays.stream(SealContext.class.getPermittedSubclasses());
    }

    @Test
    void aFieldThatIsNotBoundIsFound() {
        Planted sample = (Planted) ContextFields.sample(Planted.class);

        assertEquals(List.of(), ContextFields.unbound(Planted.class, sample::equals));
        assertEquals(
                List.of("text", "number", "time", "part"),
                ContextFields.unbound(
                        Planted.class, other -> ((Planted) other).id().equals(sample.id())));
        assertEquals(
                List.of("id"),
                ContextFields.unbound(Planted.class, other -> sameWithoutId(sample, other)));
        assertThrows(
                AssertionError.class, () -> ContextFields.unbound(Planted.class, other -> false));
    }

    private static boolean sameWithoutId(Planted sample, Record other) {
        Planted planted = (Planted) other;
        return sample.equals(
                new Planted(
                        sample.id(),
                        planted.text(),
                        planted.number(),
                        planted.time(),
                        planted.part()));
    }

    @ParameterizedTest
    @MethodSource("lockContexts")
    void eachFieldOfALockIsBound(Class<?> type) {
        try (KeyBytes key = KeyBytes.random()) {
            byte[] envelope = suite.lock(key, CONTENT, lockContext(type));

            assertEquals(
                    List.of(),
                    ContextFields.unbound(
                            type,
                            context ->
                                    opens(() -> suite.open(key, envelope, (LockContext) context))));
        }
    }

    @ParameterizedTest
    @MethodSource("sealContexts")
    void eachFieldOfASealIsBound(Class<?> type) {
        try (SealKeyPair pair = randomPair()) {
            byte[] envelope = suite.seal(pair.publicKey(), CONTENT, sealContext(type));

            assertEquals(
                    List.of(),
                    ContextFields.unbound(
                            type,
                            context ->
                                    opens(() ->
                                            suite.unseal(pair, envelope, (SealContext) context))));
        }
    }

    @ParameterizedTest
    @MethodSource("lockContexts")
    void aChangedLockOrAnotherKeyDoesNotOpen(Class<?> type) {
        LockContext context = lockContext(type);
        try (KeyBytes key = KeyBytes.random();
                KeyBytes other = KeyBytes.random()) {
            byte[] envelope = suite.lock(key, CONTENT, context);

            assertThrows(NotOpened.class, () -> suite.open(other, envelope, context));
            for (byte[] changed : changedEnvelopes(envelope)) {
                assertThrows(NotOpened.class, () -> suite.open(key, changed, context));
            }
        }
    }

    @ParameterizedTest
    @MethodSource("sealContexts")
    void aChangedSealOrAnotherPairDoesNotOpen(Class<?> type) {
        SealContext context = sealContext(type);
        try (SealKeyPair pair = randomPair();
                SealKeyPair other = randomPair()) {
            byte[] envelope = suite.seal(pair.publicKey(), CONTENT, context);

            assertThrows(NotOpened.class, () -> suite.unseal(other, envelope, context));
            for (byte[] changed : changedEnvelopes(envelope)) {
                assertThrows(NotOpened.class, () -> suite.unseal(pair, changed, context));
            }
        }
    }

    /** Also the bytes that are no field of a record: label, format version, suite and names. */
    @ParameterizedTest
    @MethodSource("lockContexts")
    void eachByteOfTheCheckDataIsBound(Class<?> type) throws GeneralSecurityException {
        byte[] checkData = CheckData.of(lockContext(type));
        try (KeyBytes key = KeyBytes.random()) {
            byte[] body = AesGcm.lock(key, CONTENT, checkData);

            assertArrayEquals(CONTENT, AesGcm.open(key, body, checkData));
            for (int at = 0; at < checkData.length; at++) {
                byte[] changed = withChangedByte(checkData, at);
                assertThrows(GeneralSecurityException.class, () -> AesGcm.open(key, body, changed));
            }
        }
    }

    @ParameterizedTest
    @MethodSource("sealContexts")
    void eachByteOfTheInfoIsBound(Class<?> type) throws GeneralSecurityException {
        byte[] info = SealInfo.of(sealContext(type));
        try (SealKeyPair pair = randomPair()) {
            byte[] body = Hpke.seal(pair.publicKey(), CONTENT, info);

            assertArrayEquals(CONTENT, Hpke.unseal(pair, body, info));
            for (int at = 0; at < info.length; at++) {
                byte[] changed = withChangedByte(info, at);
                assertThrows(
                        GeneralSecurityException.class, () -> Hpke.unseal(pair, body, changed));
            }
        }
    }

    /** Another format version, another suite, and the last byte cut. */
    private static List<byte[]> changedEnvelopes(byte[] envelope) {
        return List.of(
                withChangedByte(envelope, 0),
                withChangedByte(envelope, 1),
                Arrays.copyOf(envelope, envelope.length - 1));
    }

    private static byte[] withChangedByte(byte[] bytes, int at) {
        byte[] changed = bytes.clone();
        changed[at]++;
        return changed;
    }

    private static boolean opens(Opening opening) {
        try {
            return Arrays.equals(CONTENT, opening.open());
        } catch (NotOpened e) {
            return false;
        }
    }

    private static LockContext lockContext(Class<?> type) {
        return (LockContext) ContextFields.sample(type);
    }

    private static SealContext sealContext(Class<?> type) {
        return (SealContext) ContextFields.sample(type);
    }

    private static SealKeyPair randomPair() {
        try (KeyBytes input = KeyBytes.random()) {
            return DeriveKeyPair.of(input);
        }
    }
}
