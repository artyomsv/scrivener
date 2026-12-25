package docvault.service.web.dao;

import java.util.UUID;

/** The first request with a key, and the record that it made. */
@SuppressWarnings("ArrayRecordComponent") // Nobody compares these records, and nobody writes here.
public record StoredKey(String route, byte[] bodyCheck, UUID recordId) {}
