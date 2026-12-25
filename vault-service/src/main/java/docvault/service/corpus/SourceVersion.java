package docvault.service.corpus;

import java.time.Instant;
import java.util.Optional;

/**
 * One version of a source. Only a DRAFT and a WITHDRAWN version can be without a file, a text or a
 * signature.
 *
 * @param number 1, 2, 3 and so on for each source
 */
public record SourceVersion(
        SourceVersionId id,
        SourceId sourceId,
        int number,
        SourceVersionState state,
        Validity validity,
        Optional<OfficialFile> file,
        Optional<OfficialText> text,
        Optional<byte[]> signature,
        Instant createdAt,
        Optional<Instant> approvedAt) {}
