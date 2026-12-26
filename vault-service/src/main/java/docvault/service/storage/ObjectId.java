package docvault.service.storage;

import java.util.UUID;

/** Names the row of one stored file. The name of the file in S3 is another one, see ObjectName. */
public record ObjectId(UUID value) {}
