package docvault.service.document;

/**
 * What an upload said before its content comes.
 *
 * @param bytes the content must have exactly this size
 */
public record AnnouncedUpload(UploadId id, long bytes) {}
