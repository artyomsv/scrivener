package docvault.sandbox;

import java.util.UUID;

/** One attempt of one job. It names a unit. */
public record UnitRef(UUID jobId, int attempt) {}
