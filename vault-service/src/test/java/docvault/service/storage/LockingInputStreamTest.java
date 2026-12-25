package docvault.service.storage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.ContentPart;
import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.NotOpened;
import docvault.crypto.PaddingFrame;
import docvault.crypto.Suite1;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The locked form of a content, made while it is read (docs/spec/05, section 3.4). */
@Covers("NFR-01")
class LockingInputStreamTest {

    private static final int MIB = 1024 * 1024;

    private final KeyBytes key = KeyBytes.random();
    private final LockContext context =
            new LockContext.Content(
                    UUID.randomUUID(), "stored_object", UUID.randomUUID(), ContentPart.CONTENT, 1);

    @AfterEach
    void close() {
        key.close();
    }

    /** The sizes are around the frame, one step of 64 KiB and one locked part of 1 MiB. */
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 248, 249, 65_536, 65_537, MIB - 8, MIB, 2 * MIB + 1})
    void theStreamHasTheAnnouncedSizeAndOpens(int size) throws IOException, NotOpened {
        byte[] locked = lock(new TestText(size), size).readAllBytes();

        assertEquals(LockingInputStream.sizeFor(size), locked.length);
        assertArrayEquals(new TestText(size).readAllBytes(), open(locked, size));
    }

    /** S3 decides how much it reads at once. */
    @Test
    void smallReadsGiveTheSameContent() throws IOException, NotOpened {
        ByteArrayOutputStream locked = new ByteArrayOutputStream();
        InputStream stream = lock(new TestText(3000), 3000);
        assertEquals(0, stream.read(new byte[1], 0, 0));
        locked.write(stream.read());
        byte[] part = new byte[7];
        for (int got = stream.read(part); got != -1; got = stream.read(part)) {
            locked.write(part, 0, got);
        }

        assertEquals(-1, stream.read());
        assertArrayEquals(
                new TestText(3000).readAllBytes(), open(locked.toByteArray(), 3000));
    }

    /** The size of the source is wrong, so the stream never gets its last part. */
    @ParameterizedTest
    @ValueSource(ints = {99_999, 100_001})
    void aSourceWithAnotherSizeNeverEnds(int size) throws IOException {
        InputStream stream = lock(new TestText(size), 100_000);

        assertThrows(IOException.class, stream::readAllBytes);
        assertThrows(IOException.class, stream::read);
    }

    /** The second try could read on behind the gap. */
    @Test
    void afterAFaultOfTheSourceEachReadFails() throws IOException {
        InputStream source =
                new InputStream() {
                    private final InputStream text = new TestText(100_000);
                    private int reads;

                    @Override
                    public int read() {
                        throw new AssertionError("this would be slow");
                    }

                    @Override
                    public int read(byte[] target, int offset, int count) throws IOException {
                        reads++;
                        if (reads == 2) {
                            throw new IOException("CANARY-source");
                        }
                        return text.read(target, offset, count);
                    }
                };
        InputStream stream = lock(source, 100_000);

        assertThrows(IOException.class, stream::readAllBytes);
        assertThrows(IOException.class, stream::readAllBytes);
    }

    /** So a file of any size needs the same memory. */
    @Test
    void itReadsOnlyALittleAhead() throws IOException {
        long[] taken = new long[1];
        InputStream source =
                new InputStream() {
                    private final InputStream text = new TestText(20L * MIB);

                    @Override
                    public int read() throws IOException {
                        return text.read();
                    }

                    @Override
                    public int read(byte[] target, int offset, int count) throws IOException {
                        int got = text.read(target, offset, count);
                        taken[0] += Math.max(got, 0);
                        return got;
                    }
                };
        InputStream stream = lock(source, 20L * MIB);

        assertEquals(1, stream.read());
        assertTrue(taken[0] <= 2 * MIB, () -> "it took " + taken[0]);
        stream.skipNBytes(5L * MIB);
        assertTrue(taken[0] <= 8 * MIB, () -> "it took " + taken[0]);
    }

    private InputStream lock(InputStream source, long size) throws IOException {
        return new LockingInputStream(source, size, key, context);
    }

    private byte[] open(byte[] locked, int size) throws IOException, NotOpened {
        try (InputStream content =
                PaddingFrame.unwrap(
                        new Suite1().openStream(key, new ByteArrayInputStream(locked), context),
                        PaddingFrame.sizeFor(size))) {
            return content.readAllBytes();
        }
    }
}
