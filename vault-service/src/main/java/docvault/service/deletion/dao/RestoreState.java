package docvault.service.deletion.dao;

import java.util.Optional;

/**
 * Whether this is a restored database whose delete list still has to be done.
 *
 * @param isMarked after-restore.sql has set the mark, and no plan has ended it
 * @param confirmed the hash of the list that a person confirmed
 * @param open the tasks of the plan for which the service must wait
 */
public record RestoreState(boolean isMarked, Optional<String> confirmed, int open) {}
