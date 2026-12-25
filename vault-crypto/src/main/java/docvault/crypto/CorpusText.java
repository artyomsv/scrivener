package docvault.crypto;

import docvault.crypto.CorpusContent.Release;
import docvault.crypto.CorpusContent.SignedVersion;
import docvault.crypto.CorpusContent.Version;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Writes the bytes under each corpus signature by the table of part 06, section 16.4. */
final class CorpusText {

    /** The field of a missing value. Its length 0 is different from each real year and date. */
    private static final byte[] MISSING = {};

    private CorpusText() {}

    static byte[] of(CorpusContent content) {
        return switch (content) {
            case Version version -> of(version);
            case Release release -> of(release);
        };
    }

    private static byte[] of(Version version) {
        Encoding text =
                Encoding.of(Label.SIGN_CORPUS_VERSION)
                        .id(version.sourceVersionId())
                        .id(version.sourceId())
                        .text(version.publisher())
                        .text(version.title())
                        .text(version.url())
                        .text(version.jurisdiction())
                        .integer(version.validFromYear());
        if (version.validToYear().isPresent()) {
            text.integer(version.validToYear().getAsInt());
        } else {
            text.bytes(MISSING);
        }
        return text.text(date(version.validFrom()))
                .text(date(version.validTo()))
                .text(version.downloadedOn().toString())
                .text(version.needId().orElse(""))
                .bytes(version.fileSha256())
                .integer(version.fileBytes())
                .integer(version.pageCount())
                .bytes(version.textSha256())
                .toBytes();
    }

    private static byte[] of(Release release) {
        List<SignedVersion> versions =
                release.versions().stream()
                        .sorted((one, other) -> compare(one.versionId(), other.versionId()))
                        .toList();
        Encoding text =
                Encoding.of(Label.SIGN_CORPUS_RELEASE)
                        .id(release.releaseId())
                        .integer(release.number())
                        .integer(versions.size());
        UUID last = null;
        for (SignedVersion version : versions) {
            if (version.versionId().equals(last)) {
                throw new IllegalArgumentException("A release has the version " + last + " twice");
            }
            last = version.versionId();
            text.id(version.versionId()).bytes(version.signature());
        }
        return text.bytes(release.bundleSha256()).toBytes();
    }

    private static String date(Optional<LocalDate> value) {
        return value.map(LocalDate::toString).orElse("");
    }

    /** As unsigned bytes. {@code UUID.compareTo} compares signed numbers. */
    private static int compare(UUID one, UUID other) {
        int first =
                Long.compareUnsigned(one.getMostSignificantBits(), other.getMostSignificantBits());
        return first != 0
                ? first
                : Long.compareUnsigned(
                        one.getLeastSignificantBits(), other.getLeastSignificantBits());
    }
}
