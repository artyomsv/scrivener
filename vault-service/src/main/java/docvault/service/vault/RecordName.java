package docvault.service.vault;

import java.util.UUID;

/**
 * One locked record with all its versions.
 *
 * @param recordType the table without the schema, as in the check data
 */
public record RecordName(String recordType, UUID recordId) {}
