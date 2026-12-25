package docvault.service.vault;

import java.time.Instant;
import java.util.Optional;

/**
 * One key change of a vault.
 *
 * @param newEpoch the epoch that it started
 * @param finishedAt only in the state DONE
 */
public record KeyChange(
        int newEpoch,
        KeyChangeKind kind,
        KeyChangeState state,
        long doneRows,
        long totalRows,
        Instant startedAt,
        Optional<Instant> finishedAt) {}
