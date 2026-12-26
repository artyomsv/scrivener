package docvault.service.document;

import java.util.UUID;

/**
 * What an upload said before its content comes.
 *
 * @param bytes the content must have exactly this size
 */
public record AnnouncedUpload(UUID id, long bytes) {}
