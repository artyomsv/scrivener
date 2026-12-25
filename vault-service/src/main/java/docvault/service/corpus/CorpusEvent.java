package docvault.service.corpus;

import java.time.Instant;
import java.util.Optional;

/** Who did what with a source, and when. */
public record CorpusEvent(
        Instant at,
        String editorSub,
        CorpusAction action,
        SourceId sourceId,
        Optional<SourceVersionId> versionId,
        Optional<CorpusReleaseId> releaseId) {}
