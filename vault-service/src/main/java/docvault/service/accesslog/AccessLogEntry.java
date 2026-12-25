package docvault.service.accesslog;

import java.time.Instant;

/** One line of the access log. */
public record AccessLogEntry(long id, Instant at, AccessEvent event) {}
