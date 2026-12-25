package docvault.service.corpus;

import java.util.UUID;

/**
 * The text of an official file.
 *
 * @param object its name in the bucket "corpus"
 */
@SuppressWarnings("ArrayRecordComponent") // Nobody compares these records, and nobody writes here.
public record OfficialText(byte[] sha256, int pageCount, UUID object) {}
