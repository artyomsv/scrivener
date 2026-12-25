package docvault.service.session;

import java.time.Instant;

/** When a session ends without the user, and when it ends in any case. */
public record SessionEnds(Instant idleEndsAt, Instant totalEndsAt) {}
