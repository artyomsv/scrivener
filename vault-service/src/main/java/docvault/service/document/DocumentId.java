package docvault.service.document;

import java.util.UUID;

/** The ID of a document (docs/spec/README, section 6). */
public record DocumentId(UUID value) {}
