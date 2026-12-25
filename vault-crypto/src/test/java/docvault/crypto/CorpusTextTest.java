package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.crypto.CorpusContent.Release;
import docvault.crypto.CorpusContent.SignedVersion;
import docvault.crypto.CorpusContent.Version;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** The bytes under a signature. The file with the values is not made by code of the product. */
@Covers({"FR-51", "NFR-06"})
class CorpusTextTest {

    /** In S1 some fields have the same value. Here all differ, so two swapped fields show. */
    private static final Version DIFFERENT_VALUES =
            new Version(
                    new UUID(0, 1),
                    new UUID(0, 2),
                    "TEST-publisher",
                    "TEST-title",
                    "https://TEST.invalid/",
                    "TEST",
                    1970,
                    OptionalInt.of(1971),
                    Optional.of(LocalDate.EPOCH),
                    Optional.of(LocalDate.EPOCH.plusDays(1)),
                    LocalDate.EPOCH.plusDays(2),
                    Optional.of("TEST-need"),
                    Samples.counting(0, 32),
                    3,
                    4,
                    Samples.counting(32, 32));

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

    @Test
    void eachFieldOfAVersionHasItsOwnPlace() {
        assertArrayEquals(
                Encoding.of(Label.SIGN_CORPUS_VERSION)
                        .id(new UUID(0, 1))
                        .id(new UUID(0, 2))
                        .text("TEST-publisher")
                        .text("TEST-title")
                        .text("https://TEST.invalid/")
                        .text("TEST")
                        .integer(1970)
                        .integer(1971)
                        .text("1970-01-01")
                        .text("1970-01-02")
                        .text("1970-01-03")
                        .text("TEST-need")
                        .bytes(Samples.counting(0, 32))
                        .integer(3)
                        .integer(4)
                        .bytes(Samples.counting(32, 32))
                        .toBytes(),
                CorpusText.of(DIFFERENT_VALUES));
    }

    /** Its bytes would be those of a missing ID. */
    @Test
    void anEmptyIdOfANeedIsRefused() {
        Optional<String> empty = Optional.of("");

        assertThrows(IllegalArgumentException.class, () -> CorpusSamples.withNeed(empty));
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
