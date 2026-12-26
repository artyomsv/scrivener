package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** T-CRY-09 for a stream: the content comes back with its exact size, but not from a bad frame. */
@Covers("NFR-01")
class UnwrappingInputTest {

    private final KeyBytes key = KeyBytes.random();

    @AfterEach
    void closeKey() {
        key.close();
    }

    /** With an end of the content at the border of a part too. */
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 248, 249, 100_000, Streams.FIRST - 8, Streams.FIRST, 2_500_000})
    void theContentComesBackWithItsExactSize(int size) throws NotOpened, IOException {
        byte[] content = Streams.content(size);

        try (InputStream opened = open(PaddingFrame.wrap(content))) {
            assertArrayEquals(content, opened.readAllBytes());
            assertEquals(-1, opened.read());
        }
    }

    @Test
    void singleBytesAreTheSameContent() throws NotOpened, IOException {
        byte[] content = Streams.content(300);
        content[299] = (byte) 0xFF;

        try (InputStream opened = open(PaddingFrame.wrap(content))) {
            for (byte expected : content) {
                assertEquals(Byte.toUnsignedInt(expected), opened.read());
            }
            assertEquals(-1, opened.read());
        }
    }

    @Test
    void theHeadIsTheStartOfTheFrame() {
        assertArrayEquals(
                Arrays.copyOf(PaddingFrame.wrap(new byte[300]), 8), PaddingFrame.head(300));
        assertThrows(IllegalArgumentException.class, () -> PaddingFrame.head(-1));
    }

    @ParameterizedTest
    @ValueSource(longs = {99, 0, 249, 256, -1, Long.MIN_VALUE, Long.MAX_VALUE, 1L << 32})
    void aWrongLengthIsRefused(long length) {
        byte[] frame = PaddingFrame.wrap(Streams.content(100));
        ByteBuffer.wrap(frame).putLong(length);

        assertThrows(StreamNotOpened.class, () -> readAll(frame, frame.length));
    }

    /** The size comes from the row in the database. */
    @Test
    void aFrameOfAnotherSizeIsRefused() {
        byte[] frame = PaddingFrame.wrap(Streams.content(100));

        assertThrows(StreamNotOpened.class, () -> readAll(frame, 272));
        for (int size : new int[] {0, 7, 8, 50, 108, 255, 257}) {
            byte[] other = Arrays.copyOf(frame, size);
            assertThrows(StreamNotOpened.class, () -> readAll(other, 256), () -> "size " + size);
        }
    }

    /** Else a reader has the whole content, and hears of the fault too late or never. */
    @Test
    void theLastByteWaitsForTheCheckOfTheRest() throws NotOpened, IOException {
        byte[] frame = PaddingFrame.wrap(Streams.content(100));
        frame[255] = 1;

        try (InputStream opened = open(frame)) {
            assertEquals(99, opened.readNBytes(99).length);
            assertThrows(StreamNotOpened.class, opened::read);
            IOException again = assertThrows(IOException.class, opened::read);
            assertFalse(again instanceof StreamNotOpened);
        }
    }

    @Test
    void theEndOfTheResultClosesTheSource() throws NotOpened, IOException {
        AtomicBoolean isClosed = new AtomicBoolean();
        byte[] envelope = Streams.lock(key, PaddingFrame.wrap(new byte[1]));
        InputStream source =
                new FilterInputStream(new ByteArrayInputStream(envelope)) {
                    @Override
                    public void close() throws IOException {
                        isClosed.set(true);
                        super.close();
                    }
                };
        OpeningInput frame = new Suite1().openStream(key, source, Streams.CONTEXT);

        InputStream opened = PaddingFrame.unwrap(frame, 256);
        opened.close();

        assertTrue(isClosed.get());
        assertThrows(IOException.class, opened::read);
    }

    private InputStream open(byte[] frame) throws NotOpened, IOException {
        return PaddingFrame.unwrap(Streams.open(key, Streams.lock(key, frame)), frame.length);
    }

    private void readAll(byte[] frame, long frameSize) throws NotOpened, IOException {
        OpeningInput opening = Streams.open(key, Streams.lock(key, frame));
        try (InputStream opened = PaddingFrame.unwrap(opening, frameSize)) {
            opened.readAllBytes();
        }
    }
}
