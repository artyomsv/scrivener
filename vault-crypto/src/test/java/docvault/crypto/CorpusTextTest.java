package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.crypto.CorpusContent.Release;
import docvault.crypto.CorpusContent.SignedVersion;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** The bytes under a signature. The file with the values is not made by code of the product. */
@Covers({"FR-51", "NFR-06"})
class CorpusTextTest {

    static Stream<Arguments> contents() {
        return Stream.of(
                Arguments.of("S1", CorpusSamples.VERSION),
                Arguments.of("S2", CorpusSamples.WITHOUT_OPTIONAL_FIELDS),
                Arguments.of("S3", CorpusSamples.RELEASE));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("contents")
    void writesTheBytesOfTheSpecification(String id, CorpusContent content) {
        assertArrayEquals(CorpusSamples.value(id, "bytes"), CorpusText.of(content));
    }

    @Test
    void aVersionWithAllFieldsIsTheEncodingE6() {
        assertArrayEquals(Vectors.encoding("E6"), CorpusText.of(CorpusSamples.VERSION));
    }

    /** Four fields with the length 0: a year less has 4 bytes less, a date 10 and the need 9. */
    @Test
    void aMissingOptionalFieldHasTheLengthZero() {
        int all = CorpusText.of(CorpusSamples.VERSION).length;
        int less = CorpusText.of(CorpusSamples.WITHOUT_OPTIONAL_FIELDS).length;

        assertEquals(4 + 10 + 10 + 9, all - less);
    }

    @Test
    void aReleaseWithoutAVersionIsPossible() {
        Release release = CorpusSamples.RELEASE;
        Release empty =
                new Release(
                        release.releaseId(), release.number(), List.of(), release.bundleSha256());

        assertArrayEquals(
                Encoding.of(Label.SIGN_CORPUS_RELEASE)
                        .id(release.releaseId())
                        .integer(1)
                        .integer(0)
                        .bytes(release.bundleSha256())
                        .toBytes(),
                CorpusText.of(empty));
    }

    @Test
    void aReleaseWithAVersionTwiceIsRefused() {
        SignedVersion version = new SignedVersion(new UUID(0, 1), new byte[] {1});
        SignedVersion same = new SignedVersion(new UUID(0, 1), new byte[] {2});
        SignedVersion other = new SignedVersion(new UUID(0, 2), new byte[] {1});
        Release release =
                new Release(
                        new UUID(0, 0), 1, List.of(version, other, same), Samples.counting(0, 32));

        assertThrows(IllegalArgumentException.class, () -> CorpusText.of(release));
    }

    @Test
    void aHashOfAnotherSizeIsRefused() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new Release(new UUID(0, 0), 1, List.of(), Samples.counting(0, 31)));
    }
}
