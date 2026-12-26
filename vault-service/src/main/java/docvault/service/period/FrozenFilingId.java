package docvault.service.period;

import java.util.UUID;

/** Names one frozen copy of a return. It says nothing about the year. */
public record FrozenFilingId(UUID value) {}
