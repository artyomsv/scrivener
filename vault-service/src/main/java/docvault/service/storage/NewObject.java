package docvault.service.storage;

import java.util.UUID;

/**
 * A file that shall be stored.
 *
 * @param ownerId the record that will name it, in the table of the kind
 * @param contentBytes the size before the padding. The stream must have exactly this size
 */
public record NewObject(ObjectKind kind, UUID ownerId, long contentBytes) {}
