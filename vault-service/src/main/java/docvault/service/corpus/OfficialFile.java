package docvault.service.corpus;

import java.util.UUID;

/**
 * The official file of a source version.
 *
 * @param object its name in the bucket "corpus"
 */
@SuppressWarnings("ArrayRecordComponent") // Nobody compares these records, and nobody writes here.
public record OfficialFile(String mediaType, int bytes, byte[] sha256, UUID object) {}
