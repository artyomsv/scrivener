package docvault.service.corpus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A signed list of approved source versions. It never changes.
 *
 * @param versionIds sorted as unsigned bytes, as in the signature
 * @param bundleObject the name of the bundle in the bucket "corpus"
 */
@SuppressWarnings("ArrayRecordComponent") // Nobody compares these records, and nobody writes here.
public record CorpusRelease(
        CorpusReleaseId id,
        int number,
        List<SourceVersionId> versionIds,
        UUID bundleObject,
        byte[] bundleSha256,
        byte[] signature,
        Instant createdAt) {}
