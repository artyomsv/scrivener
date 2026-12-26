package docvault.service.storage;

import java.util.UUID;

/**
 * This installation, as the database knows it (docs/spec/02, section 12.4).
 *
 * @param isMarked true when both buckets had their marker once. From then on, the service never
 *     writes a missing one again
 */
public record Installation(UUID id, boolean isMarked) {}
