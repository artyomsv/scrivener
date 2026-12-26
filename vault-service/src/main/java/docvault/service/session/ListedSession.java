package docvault.service.session;

import java.time.Instant;

/** A session that has not ended, for the list of its user. */
public record ListedSession(
        VaultSessionId id,
        boolean isOfThisBrowser,
        DeviceType device,
        Instant startedAt,
        Instant lastActiveAt,
        SessionEnds ends,
        String secret) {}
