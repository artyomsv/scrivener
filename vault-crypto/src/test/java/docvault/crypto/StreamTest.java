package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Locks and opens streams (part 01, section 5). The damaged ones are in StreamDamageTest. */
class StreamTest {

    private final Suite1 suite = new Suite1();

    /** V11 of part 01, section 21.2. */
    @Test
    void opensTheStreamOfTheSpecification() throws NotOpened, IOException {
        try (KeyBytes key = KeyBytes.copyOf(Vectors.value("V11", "input"));
                OpeningInput stream = Streams.open(key, Vectors.value("V11", "envelope"))) {
            assertEquals("TEST-content", new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            assertTrue(stream.isComplete());
        }
    }

    /**
     * The sizes of set T4 and of T-CRY-03 without the 50 MB. The locked size is 2 + 40 bytes, the
     * content, and 16 bytes for each part.
     */
    @ParameterizedTest
    @CsvSource({
        "0, 58",
        "1, 59",
        "1048520, 1048578",
        "1048521, 1048595",
        "1048575, 1048649",
        "1048576, 1048650",
        "1048577, 1048651",
        "3145640, 3145730"
    })
    void eachSizeComesBack(int size, int lockedSize) throws NotOpened, IOException {
        byte[] content = Streams.content(size);
        try (KeyBytes key = KeyBytes.random()) {
            byte[] envelope = Streams.lock(key, content);

            assertEquals(lockedSize, envelope.length);
            assertEquals(lockedSize, suite.lockedStreamSize(size));
            assertArrayEquals(new byte[] {1, 1, 40}, Arrays.copyOf(envelope, 3));
            try (OpeningInput stream = Streams.open(key, envelope)) {
                assertArrayEquals(content, stream.readAllBytes());
                assertTrue(stream.isComplete());
            }
        }
    }

    /** The steps of the caller do not fit to the parts. */
    @Test
    void theStepsOfTheCallerDoNotMatter() throws NotOpened, IOException {
        byte[] content = Streams.content(Streams.FIRST + Streams.NEXT + 1);
        try (KeyBytes key = KeyBytes.random()) {
            ByteArrayOutputStream target = new ByteArrayOutputStream();
            try (LockingOutput stream = suite.lockStream(key, target, Streams.CONTEXT)) {
                stream.write(content[0]);
                for (int at = 1; at < content.length; at += 100_003) {
                    stream.write(content, at, Math.min(100_003, content.length - at));
                }
                stream.finish();
            }

            try (OpeningInput stream = Streams.open(key, target.toByteArray())) {
                assertEquals(content[0], (byte) stream.read());
                byte[] rest = stream.readNBytes(content.length - 1);
                assertArrayEquals(Arrays.copyOfRange(content, 1, content.length), rest);
            }
        }
    }

    @Test
    void theStreamIsCompleteOnlyAfterItsEnd() throws NotOpened, IOException {
        byte[] content = Streams.content(100);
        try (KeyBytes key = KeyBytes.random();
                OpeningInput stream = Streams.open(key, Streams.lock(key, content))) {
            assertFalse(stream.isComplete());
            assertArrayEquals(content, stream.readNBytes(100));
            assertFalse(stream.isComplete());

            assertEquals(-1, stream.read());
            assertTrue(stream.isComplete());
            assertEquals(-1, stream.read());
            assertEquals(0, stream.read(new byte[1], 0, 0));
        }
    }

    @Test
    void aStreamThatIsClosedTooEarlyIsNeverComplete() throws NotOpened, IOException {
        try (KeyBytes key = KeyBytes.random()) {
            OpeningInput stream = Streams.open(key, Streams.lock(key, Streams.content(100)));
            assertEquals(1, stream.read());
            stream.close();

            assertThrows(IOException.class, stream::read);
            assertFalse(stream.isComplete());
        }
    }

    @Test
    void nothingFollowsTheEnd() throws IOException {
        ByteArrayOutputStream target = new ByteArrayOutputStream();
        try (KeyBytes key = KeyBytes.random();
                LockingOutput stream = suite.lockStream(key, target, Streams.CONTEXT)) {
            stream.finish();
            int size = target.size();

            assertThrows(IOException.class, () -> stream.write(1));
            assertThrows(IOException.class, stream::finish);
            assertEquals(size, target.size());
        }
    }

    @Test
    void twoStreamsOfOneContentAreDifferent() throws IOException {
        try (KeyBytes key = KeyBytes.random()) {
            byte[] first = Streams.lock(key, new byte[100]);
            byte[] second = Streams.lock(key, new byte[100]);

            // The salt, then the nonce prefix.
            assertFalse(Arrays.equals(first, 3, 35, second, 3, 35));
            assertFalse(Arrays.equals(first, 35, 42, second, 35, 42));
        }
    }

    /** Only these ways lead to the cipher, and none asks for a salt or a nonce. */
    @Test
    void nobodyCanGiveASaltOrANonce() throws NoSuchMethodException {
        List<String> names =
                Arrays.stream(AesGcmStream.class.getDeclaredMethods())
                        .filter(method -> !Modifier.isPrivate(method.getModifiers()))
                        .map(Method::getName)
                        .sorted()
                        .toList();

        assertEquals(List.of("lock", "open", "size"), names);
        assertEquals(
                OutputStream.class,
                AesGcmStream.class
                        .getDeclaredMethod("lock", KeyBytes.class, OutputStream.class, byte[].class)
                        .getReturnType());
    }

    @Test
    void aClosedKeyLocksAndOpensNothing() {
        KeyBytes closed = KeyBytes.random();
        closed.close();
        InputStream source = new ByteArrayInputStream(Vectors.value("V11", "envelope"));

        assertThrows(
                IllegalStateException.class,
                () -> suite.lockStream(closed, new ByteArrayOutputStream(), Streams.CONTEXT));
        assertThrows(
                IllegalStateException.class,
                () -> suite.openStream(closed, source, Streams.CONTEXT));
    }

    @Test
    void aSizeIsNeverNegative() {
        assertThrows(IllegalArgumentException.class, () -> suite.lockedStreamSize(-1));
    }
}
