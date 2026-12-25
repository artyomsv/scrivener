package docvault.service.corpus;

import java.util.UUID;

/** The ID of one version of a source (docs/spec/README, section 6). */
public record SourceVersionId(UUID value) {}
