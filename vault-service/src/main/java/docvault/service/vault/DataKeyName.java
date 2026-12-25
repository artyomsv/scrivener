package docvault.service.vault;

import docvault.crypto.ContentPart;
import java.util.UUID;

/**
 * What a data key opens: one part of one version of a record (docs/spec/02, section 8).
 *
 * @param recordType the table without the schema, as in the check data
 */
public record DataKeyName(String recordType, UUID recordId, ContentPart part, int version) {}
