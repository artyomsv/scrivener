package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T-CRY-09: only padded sizes appear, and the content comes back with its exact size. */
@Covers("NFR-01")
class PaddingFrameTest {

    /** The first three rows are the table of part 02, section 11. */
    @ParameterizedTest
    @CsvSource({
        "10, 256",
        "2500, 2560",
        "50000008, 50331648",
        "0, 256",
        "256, 256",
        "257, 272",
        "2560, 2560",
        "2561, 2688"
    })
    void theSizesOfTheSpecification(long length, long padded) {
        assertEquals(padded, PaddingFrame.paddedLength(length));
    }

    /** The padding test of part 02, section 16.2. The seed is fixed, so a fault comes again. */
    @Test
    void aPaddedSizeIsNeverSmallerAndAtMost12PercentLarger() {
        Random random = new Random(1970);
        for (int round = 0; round < 100_000; round++) {
            long length = random.nextInt(60_000_001);
            long padded = PaddingFrame.paddedLength(length);

            assertTrue(padded >= Math.max(length, 256), () -> "too small for " + length);
            assertTrue(length <= 256 || padded * 100 <= length * 112, () -> "large: " + length);
            assertEquals(padded, PaddingFrame.paddedLength(padded), () -> "no step: " + length);
        }
    }

    /** From 256 to 512 bytes a step has 16 bytes. */
    @Test
    void onlyTheStepsAppearAsSizesOfAFrame() {
        List<Integer> sizes =
                IntStream.rangeClosed(0, 504)
                        .map(size -> PaddingFrame.wrap(new byte[size]).length)
                        .distinct()
                        .boxed()
                        .toList();

        assertEquals(
                IntStream.iterate(256, size -> size <= 512, size -> size + 16).boxed().toList(),
                sizes);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 247, 248, 249, 2492, 2552, 2553, 1_048_576})
    void theContentComesBackWithItsExactSize(int size) throws NotOpened {
        byte[] content = new byte[size];
        Arrays.fill(content, (byte) 0x77);

        byte[] frame = PaddingFrame.wrap(content);

        assertEquals(PaddingFrame.sizeFor(size), frame.length);
        assertEquals(size, ByteBuffer.wrap(frame).getLong());
        assertArrayEquals(content, PaddingFrame.unwrap(frame));
    }

    /** Zero bytes at the end of a content are content. */
    @Test
    void zeroBytesOfTheContentStay() throws NotOpened {
        assertArrayEquals(new byte[300], PaddingFrame.unwrap(PaddingFrame.wrap(new byte[300])));
    }

    /** 100 bytes of content: 99 leaves a byte in the padding, 249 needs a larger frame. */
    @ParameterizedTest
    @ValueSource(longs = {99, 0, 249, 256, -1, Long.MIN_VALUE, Long.MAX_VALUE, 1L << 32})
    void aWrongLengthIsRefused(long length) {
        byte[] frame = filled(100);
        ByteBuffer.wrap(frame).putLong(length);

        assertRefused(frame);
    }

    @ParameterizedTest
    @ValueSource(ints = {108, 109, 200, 255})
    void aByteInThePaddingIsRefused(int place) {
        byte[] frame = filled(100);
        frame[place] = 1;

        assertRefused(frame);
    }

    /** The length and the zero bytes are right, but no writer makes a frame of this size. */
    @ParameterizedTest
    @ValueSource(ints = {0, 7, 8, 108, 255, 257, 272, 512})
    void aFrameOfAnotherSizeIsRefused(int size) {
        assertRefused(Arrays.copyOf(filled(100), size));
    }

    @Test
    void aNegativeSizeHasNoFrame() {
        assertThrows(IllegalArgumentException.class, () -> PaddingFrame.sizeFor(-1));
    }

    private static byte[] filled(int size) {
        byte[] content = new byte[size];
        Arrays.fill(content, (byte) 0x77);
        return PaddingFrame.wrap(content);
    }

    private static void assertRefused(byte[] frame) {
        NotOpened refusal = assertThrows(NotOpened.class, () -> PaddingFrame.unwrap(frame));
        assertEquals(NotOpened.Reason.NOT_OPENED, refusal.reason());
    }
}
