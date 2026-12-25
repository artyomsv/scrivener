package docvault.service.corpus;

import java.util.UUID;

/** The ID of a release of the corpus (docs/spec/README, section 6). */
public record CorpusReleaseId(UUID value) {}
