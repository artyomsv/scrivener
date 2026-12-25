package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Locks and opens small values (part 01, section 5). */
class Suite1Test {

    private static final int MAX_CONTENT = 16 * 1024 * 1024;

    private static final UUID SESSION = UUID.fromString("00000000-0000-4000-8000-000000000005");

    private static final LockContext.Content CONTENT =
            new LockContext.Content(
                    Vectors.VAULT, "upload", Vectors.RECORD, ContentPart.CONTENT, 1);

    private static final LockContext.DataKey DATA_KEY =
            new LockContext.DataKey(
                    Vectors.VAULT, "upload", Vectors.RECORD, ContentPart.CONTENT, 1, 1);

    private final Suite1 suite = new Suite1();

    static Stream<Arguments> contexts() {
        return Stream.of(
                Arguments.of("V6", CONTENT),
                Arguments.of("V5", DATA_KEY),
                Arguments.of("E2", new LockContext.OldVaultKey(Vectors.VAULT, 1, 2)),
                Arguments.of("E3", new LockContext.ResultSecret(Vectors.VAULT, Vectors.JOB, 1)),
                Arguments.of(
                        "E5", new LockContext.Result(Vectors.VAULT, Vectors.JOB, 1, "SCAN", 0)),
                Arguments.of(
                        "V15", new LockContext.Result(Vectors.VAULT, Vectors.JOB, 1, "OCR", 1)),
                Arguments.of(
                        "E4",
                        new LockContext.Session(
                                Vectors.VAULT,
                                SESSION,
                                "TEST-sub",
                                "TEST-sid",
                                1,
                                Instant.ofEpochSecond(1))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("contexts")
    void eachContextWritesTheCheckDataOfTheSpecification(String id, LockContext context) {
        assertArrayEquals(Vectors.encoding(id), CheckData.of(context));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("contexts")
    void aLockedKeyHas62BytesAndOpensAgain(String id, LockContext context) throws NotOpened {
        byte[] content = Samples.counting(0x60, 32);
        try (KeyBytes key = KeyBytes.random()) {
            byte[] envelope = suite.lock(key, content, context);

            assertEquals(62, envelope.length, id);
            assertEquals(1, envelope[0]);
            assertEquals(1, envelope[1]);
            assertArrayEquals(content, suite.open(key, envelope, context));
        }
    }

    @Test
    void theContextsAreAllTested() {
        Set<Class<?>> tested =
                contexts()
                        .<Class<?>>map(entry -> entry.get()[1].getClass())
                        .collect(Collectors.toSet());

        assertEquals(Set.of(LockContext.class.getPermittedSubclasses()), tested);
    }

    @Test
    void opensTheLockedDataKeyOfTheSpecification() throws NotOpened {
        try (KeyBytes key = KeyBytes.copyOf(Vectors.value("V5", "input"))) {
            assertArrayEquals(
                    Vectors.value("V5", "output"),
                    suite.open(key, Vectors.value("V5", "envelope"), DATA_KEY));
        }
    }

    @Test
    void opensTheLockedContentOfTheSpecification() throws NotOpened {
        try (KeyBytes key = KeyBytes.copyOf(Vectors.value("V6", "input"))) {
            byte[] content = suite.open(key, Vectors.value("V6", "envelope"), CONTENT);

            assertEquals("TEST-content", new String(content, StandardCharsets.UTF_8));
        }
    }

    @ParameterizedTest
    @CsvSource({
        "0, 0, UNKNOWN_FORMAT",
        "0, 2, UNKNOWN_FORMAT",
        "0, -1, UNKNOWN_FORMAT",
        "1, 0, UNKNOWN_FORMAT",
        "1, 2, UNKNOWN_FORMAT",
        "2, 0, NOT_OPENED",
        "14, 0, NOT_OPENED",
        "61, 0, NOT_OPENED"
    })
    void aChangedByteStopsTheOpening(int place, byte value, NotOpened.Reason reason) {
        byte[] envelope = Vectors.value("V5", "envelope");
        envelope[place] = value;

        assertEquals(reason, reasonOf("V5", envelope, DATA_KEY));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 14, 29, 61})
    void aShortEnvelopeIsNotOpened(int size) {
        byte[] envelope = Arrays.copyOf(Vectors.value("V5", "envelope"), size);

        assertEquals(NotOpened.Reason.NOT_OPENED, reasonOf("V5", envelope, DATA_KEY));
    }

    @Test
    void anotherContextOrAnotherKeyIsNotOpened() {
        byte[] envelope = Vectors.value("V5", "envelope");
        LockContext nextEpoch =
                new LockContext.DataKey(
                        Vectors.VAULT, "upload", Vectors.RECORD, ContentPart.CONTENT, 1, 2);

        assertEquals(NotOpened.Reason.NOT_OPENED, reasonOf("V5", envelope, nextEpoch));
        assertEquals(NotOpened.Reason.NOT_OPENED, reasonOf("V5", envelope, CONTENT));
        assertEquals(NotOpened.Reason.NOT_OPENED, reasonOf("V6", envelope, DATA_KEY));
    }

    @Test
    void twoLocksOfOneValueAreDifferent() {
        try (KeyBytes key = KeyBytes.random()) {
            byte[] first = suite.lock(key, new byte[32], CONTENT);
            byte[] second = suite.lock(key, new byte[32], CONTENT);

            assertFalse(Arrays.equals(nonce(first), nonce(second)));
        }
    }

    /** No other method locks, and this one asks for no nonce. */
    @Test
    void nobodyCanGiveANonce() {
        List<List<Class<?>>> locks =
                Stream.of(Suite1.class, AesGcm.class)
                        .flatMap(type -> Arrays.stream(type.getDeclaredMethods()))
                        .filter(method -> method.getName().equals("lock"))
                        .map(method -> List.of(method.getParameterTypes()))
                        .toList();

        assertEquals(
                List.of(
                        List.of(KeyBytes.class, byte[].class, LockContext.class),
                        List.of(KeyBytes.class, byte[].class, byte[].class)),
                locks);
    }

    /** A second way to lock, under another name, could take a nonce. */
    @Test
    void theCipherHasNoOtherWayIn() {
        List<String> names =
                Arrays.stream(AesGcm.class.getDeclaredMethods())
                        .filter(method -> !Modifier.isPrivate(method.getModifiers()))
                        .map(Method::getName)
                        .sorted()
                        .toList();

        assertEquals(List.of("lock", "open"), names);
    }

    @Test
    void contentHasMax16MiB() throws NotOpened {
        try (KeyBytes key = KeyBytes.random()) {
            byte[] largest = new byte[MAX_CONTENT];
            assertArrayEquals(largest, suite.open(key, suite.lock(key, largest, CONTENT), CONTENT));

            byte[] tooLarge = new byte[MAX_CONTENT + 1];
            assertThrows(IllegalArgumentException.class, () -> suite.lock(key, tooLarge, CONTENT));
            assertThrows(NotOpened.class, () -> suite.open(key, lockedWithoutLimit(key), CONTENT));
        }
    }

    /** Good in all but its size. */
    private static byte[] lockedWithoutLimit(KeyBytes key) {
        byte[] body = AesGcm.lock(key, new byte[MAX_CONTENT + 1], CheckData.of(CONTENT));
        byte[] envelope = new byte[body.length + 2];
        envelope[0] = 1;
        envelope[1] = 1;
        System.arraycopy(body, 0, envelope, 2, body.length);
        return envelope;
    }

    @Test
    void aClosedKeyLocksNothing() {
        KeyBytes closed = KeyBytes.random();
        closed.close();

        assertThrows(IllegalStateException.class, () -> suite.lock(closed, new byte[1], CONTENT));
        assertThrows(
                IllegalStateException.class,
                () -> suite.open(closed, Vectors.value("V6", "envelope"), CONTENT));
    }

    @Test
    void theTextOfASessionHasNoNameOfTheLogin() {
        LockContext session =
                new LockContext.Session(
                        Vectors.VAULT, SESSION, "CANARY-sub", "CANARY-sid", 1, Instant.EPOCH);

        assertFalse(session.toString().contains("CANARY"), session.toString());
    }

    private NotOpened.Reason reasonOf(String keyOf, byte[] envelope, LockContext context) {
        try (KeyBytes key = KeyBytes.copyOf(Vectors.value(keyOf, "input"))) {
            NotOpened refusal =
                    assertThrows(NotOpened.class, () -> suite.open(key, envelope, context));
            assertEquals(refusal.reason().name(), refusal.getMessage());
            return refusal.reason();
        }
    }

    private static byte[] nonce(byte[] envelope) {
        return Arrays.copyOfRange(envelope, 2, 14);
    }
}
