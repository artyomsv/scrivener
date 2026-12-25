package docvault.crypto;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * What the corpus key signs: one record for each row of part 06, section 16.4, with the fields in
 * that order. A caller cannot forget a field, because each record asks for all of them.
 */
@SuppressWarnings("ArrayRecordComponent") // Nobody compares these records, and nobody writes here.
public sealed interface CorpusContent {

    /**
     * A source version, with all fields of FR-51.
     *
     * @param validToYear empty for an open end
     */
    record Version(
            UUID sourceVersionId,
            UUID sourceId,
            String publisher,
            String title,
            String url,
            String jurisdiction,
            int validFromYear,
            OptionalInt validToYear,
            Optional<LocalDate> validFrom,
            Optional<LocalDate> validTo,
            LocalDate downloadedOn,
            Optional<String> needId,
            byte[] fileSha256,
            int fileBytes,
            int pageCount,
            byte[] textSha256)
            implements CorpusContent {

        /** An empty ID of a need would have the same bytes as a missing one. */
        public Version {
            if (needId.filter(String::isEmpty).isPresent()) {
                throw new IllegalArgumentException("The ID of a need is empty");
            }
            requireSha256(fileSha256);
            requireSha256(textSha256);
        }
    }

    /**
     * A release.
     *
     * @param versions in any order; each ID only once
     */
    record Release(UUID releaseId, int number, List<SignedVersion> versions, byte[] bundleSha256)
            implements CorpusContent {

        public Release {
            versions = List.copyOf(versions);
            requireSha256(bundleSha256);
        }
    }

    /** One version of a release, with the signature of its {@link Version}. */
    record SignedVersion(UUID versionId, byte[] signature) {}

    private static void requireSha256(byte[] hash) {
        if (hash.length != 32) {
            throw new IllegalArgumentException("A SHA-256 has 32 bytes and not " + hash.length);
        }
    }
}
