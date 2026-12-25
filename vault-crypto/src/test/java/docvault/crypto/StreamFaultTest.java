package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-CRY-05 in Java, with the cases of set T8: a source or a target that fails in the middle never
 * leaves a stream that opens.
 */
@Covers("NFR-06")
class StreamFaultTest {

    private final Suite1 suite = new Suite1();

    private final KeyBytes key = KeyBytes.random();

    private final IOException fault = new IOException("TEST-fault");

    /** After 1,000 bytes, and before, at and after the borders of the parts. */
    @ParameterizedTest
    @ValueSource(ints = {0, 1000, 1_048_519, 1_048_520, 1_048_521, 2_097_080, 2_097_081})
    void aFailedSourceLeavesNoStreamThatOpens(int size) throws NotOpened, IOException {
        ByteArrayOutputStream target = new ByteArrayOutputStream();
        IOException reported =
                assertThrows(
                        IOException.class,
                        () -> {
                            try (LockingOutput stream =
                                    suite.lockStream(key, target, Streams.CONTEXT)) {
                                stream.write(Streams.content(size));
                                throw fault;
                            }
                        });

        assertSame(fault, reported);
        assertNothingOpens(target.toByteArray());
    }

    /** The caller forgets the end. Nobody may find that out only at the reading. */
    @Test
    void aStreamWithoutAnEndIsAFault() throws NotOpened, IOException {
        ByteArrayOutputStream target = new ByteArrayOutputStream();
        LockingOutput stream = suite.lockStream(key, target, Streams.CONTEXT);
        stream.write(Streams.content(1000));

        assertThrows(IOException.class, stream::close);
        assertThrows(IOException.class, stream::finish);
        stream.close();
        assertNothingOpens(target.toByteArray());
    }

    @Test
    void aFailedTargetGetsNoEnd() throws NotOpened, IOException {
        TargetThatFailsOnce target = new TargetThatFailsOnce();
        LockingOutput stream = suite.lockStream(key, target, Streams.CONTEXT);
        target.fails = true;

        byte[] content = Streams.content(Streams.FIRST + 1);
        assertSame(fault, assertThrows(IOException.class, () -> stream.write(content)));
        assertThrows(IOException.class, () -> stream.write(1));
        assertThrows(IOException.class, stream::finish);
        assertThrows(IOException.class, stream::close);
        assertNothingOpens(target.kept.toByteArray());
    }

    @Test
    void theTargetIsClosedWithTheStreamAndNotAtTheEnd() throws IOException {
        TargetThatFailsOnce target = new TargetThatFailsOnce();
        LockingOutput stream = suite.lockStream(key, target, Streams.CONTEXT);
        stream.finish();
        assertFalse(target.closed);

        stream.close();
        assertTrue(target.closed);
    }

    /**
     * The source of the reader fails once and could go on. The fault is no wrong part, and the
     * reader does not go on.
     */
    @ParameterizedTest
    @ValueSource(ints = {2, 20, 42, 1000, 1_048_578})
    void aFailedSourceOfTheReaderIsReported(int good) throws NotOpened, IOException {
        byte[] envelope = Streams.lock(key, Streams.content(Streams.FIRST + 100));
        InputStream source =
                new SequenceInputStream(
                        Collections.enumeration(
                                List.of(
                                        new ByteArrayInputStream(envelope, 0, good),
                                        new SourceThatFailsOnce(),
                                        new ByteArrayInputStream(
                                                envelope, good, envelope.length - good))));

        try (OpeningInput stream = suite.openStream(key, source, Streams.CONTEXT)) {
            assertSame(fault, assertThrows(IOException.class, stream::readAllBytes));
            assertThrows(IOException.class, stream::readAllBytes);
            assertFalse(stream.isComplete());
        }
    }

    private void assertNothingOpens(byte[] envelope) throws NotOpened, IOException {
        try (OpeningInput stream = Streams.open(key, envelope)) {
            assertThrows(StreamNotOpened.class, stream::readAllBytes);
            assertFalse(stream.isComplete());
        }
    }

    private final class TargetThatFailsOnce extends OutputStream {

        private final ByteArrayOutputStream kept = new ByteArrayOutputStream();

        private boolean fails;

        private boolean closed;

        @Override
        public void write(int value) throws IOException {
            write(new byte[] {(byte) value}, 0, 1);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            if (fails) {
                fails = false;
                throw fault;
            }
            kept.write(bytes, offset, length);
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private final class SourceThatFailsOnce extends InputStream {

        private boolean failed;

        @Override
        public int read() throws IOException {
            return read(new byte[1], 0, 1);
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            if (failed) {
                return -1;
            }
            failed = true;
            throw fault;
        }
    }
}
