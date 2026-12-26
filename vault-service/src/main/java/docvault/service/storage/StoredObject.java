package docvault.service.storage;

import java.util.UUID;

/**
 * The row of one file in S3 (docs/spec/02, section 6.6).
 *
 * @param paddedBytes the size of the frame before it is locked
 * @param formatVersion the first byte of the file
 */
public record StoredObject(
        ObjectId id,
        ObjectName name,
        ObjectKind kind,
        UUID ownerId,
        long paddedBytes,
        int formatVersion) {}
