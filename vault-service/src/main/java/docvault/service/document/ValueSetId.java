package docvault.service.document;

import java.util.UUID;

/** The ID of one version of the values of a document. Each version has its own. */
public record ValueSetId(UUID value) {}
