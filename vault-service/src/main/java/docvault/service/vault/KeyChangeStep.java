package docvault.service.vault;

import java.util.List;

/**
 * The result of one step. All of it counts only after the commit.
 *
 * @param memory for the next step
 * @param next what the worker does now
 * @param rows so many rows this step has read
 * @param alarms rows that did not open with the key of their epoch
 * @param unknown rows of a newer build that this step has seen for the first time
 * @param isLate the change runs for more than 24 hours
 */
record KeyChangeStep(
        KeyChangeMemory memory,
        Next next,
        int rows,
        List<LockedDataKey> alarms,
        List<LockedDataKey> unknown,
        boolean isLate) {

    enum Next {
        /** At once: the step has locked nothing that others wait for. */
        GO_ON,

        /** After a short pause, so that an upload that waits for the vault row can go on. */
        PAUSE,

        /** No key change runs, or it has stopped. The next unlock looks again. */
        LEAVE,

        /** No row needs the old key any more. */
        FORGET_OLD_KEY,

        /** The key in memory is perhaps a wrong one. */
        DROP_VAULT
    }

    static KeyChangeStep of(KeyChangeMemory memory, Next next) {
        return new KeyChangeStep(memory, next, 0, List.of(), List.of(), false);
    }

    static KeyChangeStep of(KeyChangeMemory memory, Next next, int rows, RelockRows.Treated seen) {
        return new KeyChangeStep(memory, next, rows, seen.alarms(), seen.unknown(), false);
    }
}
