package docvault.service.vault;

import java.util.Optional;
import java.util.UUID;

/**
 * What the work of a running key change reads of its row.
 *
 * @param testPlace the last data key of the new epoch that was tested, and none before it was bad
 * @param doneRows all rows that got the new key so far
 * @param isLate true after 24 hours without a stop. Then the operator must look
 */
public record RunningRelock(Optional<UUID> testPlace, long doneRows, boolean isLate) {}
