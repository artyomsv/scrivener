package docvault.service.export;

import java.util.UUID;

/** The ID of an export. It is only in the memory (docs/spec/README, section 6). */
public record ExportId(UUID value) {}
