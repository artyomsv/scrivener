package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-CRY-05 in Java: a stream that is cut, extended or has exchanged parts gives out only the good
 * parts before the damage, and never looks complete. The failed sources are in StreamFaultTest.
 */
@Covers("NFR-06")
class StreamDamageTest {

    /** Both sizes of a full part are a multiple of it. So all good bytes come out. */
    private static final int STEP = 40;

    private static final UUID OTHER = UUID.fromString("00000000-0000-4000-8000-000000000009");

    private static final byte[] CONTENT = Streams.content(Streams.FIRST + 2 * Streams.NEXT);

    private static final KeyBytes KEY = KeyBytes.random();

    /** Three full parts. */
    private static final byte[] FULL = locked(CONTENT);

    /** Two full parts and a short one. */
    private static final byte[] SHORT =
            locked(Arrays.copyOf(CONTENT, Streams.FIRST + Streams.NEXT + 100));

    private static byte[] locked(byte[] content) {
        try {
            return Streams.lock(KEY, content);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    /** The number says how many parts before the damage are good. */
    static Stream<Arguments> cutStreams() {
        return Stream.of(
                Arguments.of("the last part", Streams.join(part(0), part(1)), 1),
                Arguments.of("the last two parts", part(0), 0),
                Arguments.of("the last byte", Arrays.copyOf(FULL, FULL.length - 1), 2),
                Arguments.of("the tag", Arrays.copyOf(FULL, FULL.length - 16), 2),
                Arguments.of("in the middle", Arrays.copyOf(FULL, 2 + Streams.PART + 1000), 1),
                Arguments.of("all parts", Arrays.copyOf(FULL, 42), 0),
                Arguments.of("in the header", Arrays.copyOf(FULL, 20), 0),
                Arguments.of("the header", Arrays.copyOf(FULL, 2), 0));
    }

    static Stream<Arguments> extendedStreams() {
        return Stream.of(
                Arguments.of("a byte after a full part", Streams.join(FULL, new byte[1]), 2),
                Arguments.of("a byte after a short part", Streams.join(SHORT, new byte[1]), 2),
                Arguments.of("a tag", Streams.join(FULL, new byte[16]), 2),
                Arguments.of("the last part again", Streams.join(FULL, part(2)), 2),
                Arguments.of("a whole stream", Streams.join(FULL, FULL), 2));
    }

    static Stream<Arguments> exchangedParts() {
        byte[] sameContent = locked(CONTENT);
        return Stream.of(
                Arguments.of("swapped", Streams.join(part(0), part(2), part(1)), 1),
                Arguments.of("one is missing", Streams.join(part(0), part(2)), 1),
                Arguments.of("one is there twice", Streams.join(part(0), part(1), part(1)), 2),
                Arguments.of(
                        "one is from another stream",
                        Streams.join(part(0), Streams.part(sameContent, 1), part(2)),
                        1));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource({"cutStreams", "extendedStreams", "exchangedParts"})
    void onlyTheGoodPartsComeOut(String name, byte[] envelope, int goodParts)
            throws NotOpened, IOException {
        assertRefused(Streams.open(KEY, envelope), goodParts);
    }

    /** Header length, salt, nonce prefix, then the first and the last byte of each part. */
    @ParameterizedTest
    @CsvSource({
        "2, 0",
        "3, 0",
        "34, 0",
        "35, 0",
        "41, 0",
        "42, 0",
        "1048577, 0",
        "1048578, 1",
        "2097153, 1",
        "2097154, 2",
        "3145729, 2"
    })
    void aChangedByteStopsItsPart(int place, int goodParts) throws NotOpened, IOException {
        byte[] envelope = FULL.clone();
        envelope[place] ^= 1;

        assertRefused(Streams.open(KEY, envelope), goodParts);
    }

    @ParameterizedTest
    @CsvSource({"0, 0", "0, 2", "0, -1", "1, 0", "1, 2"})
    void anUnknownFormatIsNotTried(int place, byte value) {
        byte[] envelope = FULL.clone();
        envelope[place] = value;

        NotOpened refusal =
                assertThrows(NotOpened.class, () -> Streams.open(KEY, envelope).close());
        assertEquals(NotOpened.Reason.UNKNOWN_FORMAT, refusal.reason());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void aStreamWithoutItsFirstTwoBytesIsNotOpened(int size) {
        byte[] envelope = Arrays.copyOf(FULL, size);

        NotOpened refusal =
                assertThrows(NotOpened.class, () -> Streams.open(KEY, envelope).close());
        assertEquals(NotOpened.Reason.NOT_OPENED, refusal.reason());
    }

    @Test
    void theKeyOfAnotherRecordOpensNothing() throws NotOpened, IOException {
        try (KeyBytes other = KeyBytes.random()) {
            assertRefused(Streams.open(other, FULL), 0);
        }
    }

    static Stream<LockContext> otherContexts() {
        UUID vault = Vectors.VAULT;
        UUID record = Vectors.RECORD;
        ContentPart part = ContentPart.CONTENT;
        return Stream.of(
                new LockContext.Content(OTHER, "stored_object", record, part, 1),
                new LockContext.Content(vault, "upload", record, part, 1),
                new LockContext.Content(vault, "stored_object", OTHER, part, 1),
                new LockContext.Content(vault, "stored_object", record, ContentPart.VALUES, 1),
                new LockContext.Content(vault, "stored_object", record, part, 2),
                new LockContext.DataKey(vault, "stored_object", record, part, 1, 1));
    }

    @ParameterizedTest
    @MethodSource("otherContexts")
    void anotherContextOpensNothing(LockContext context) throws NotOpened, IOException {
        assertRefused(new Suite1().openStream(KEY, new ByteArrayInputStream(FULL), context), 0);
    }

    private static byte[] part(int number) {
        return Streams.part(FULL, number);
    }

    private static void assertRefused(OpeningInput stream, int goodParts) {
        ByteArrayOutputStream given = new ByteArrayOutputStream();
        byte[] step = new byte[STEP];
        assertThrows(
                StreamNotOpened.class,
                () -> {
                    for (int size = 0; size >= 0; size = stream.read(step)) {
                        given.write(step, 0, size);
                        Arrays.fill(step, (byte) 0);
                    }
                });

        int goodSize = goodParts == 0 ? 0 : Streams.FIRST + (goodParts - 1) * Streams.NEXT;
        assertArrayEquals(Arrays.copyOf(CONTENT, goodSize), given.toByteArray());
        assertArrayEquals(new byte[STEP], step, "the wrong part is in the array of the reader");
        assertThrows(IOException.class, stream::read);
        assertFalse(stream.isComplete());
    }
}
