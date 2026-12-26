package docvault.service.storage;

import java.time.LocalDate;
import java.util.UUID;

/** Names one file of the delete list: the day of its entry and the ID of its deletion task. */
public record DeleteListFile(LocalDate day, UUID name) {}
