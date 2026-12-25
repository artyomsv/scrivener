package docvault.service.web.dao;

import java.util.UUID;

/** The first request with a key, and the record that it made. */
public record StoredKey(String route, byte[] bodyCheck, UUID recordId) {}
