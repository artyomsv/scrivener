package docvault.service.deletion;

import docvault.service.log.CodeField;
import docvault.service.log.Field;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.SafeLog;
import docvault.service.storage.ObjectStoreException;
import docvault.service.storage.StoreFault;
import java.util.Optional;

/**
 * The lines of one kind of round of {@link ObjectPurge}, only with numbers and codes. The end of a
 * fault always has a line, also when no file is gone.
 */
final class PurgeLog {

    private final boolean writesEachFault;

    private boolean isInFault;

    /** Of the last line about a fault. Empty: a fault without a code. */
    private Optional<StoreFault> code = Optional.empty();

    /** Deleted files that have no line yet. */
    private long gone;

    /**
     * @param writesEachFault false for a round that comes so often that a long fault gets a line
     *     only at its start, when its code changes, and at its end
     */
    PurgeLog(boolean writesEachFault) {
        this.writesEachFault = writesEachFault;
    }

    /**
     * @param isWhole false when the round stopped early, so it says nothing about the end of a
     *     fault
     * @param isClosed the end of the service cuts a call, and that is no fault
     */
    void write(PurgeResult result, boolean isWhole, boolean isClosed) {
        gone += result.gone();
        boolean isOver = isInFault && result.isGood() && isWhole;
        boolean isNew = !isInFault || (code.isEmpty() && codeOf(result).isPresent());
        if (!result.isGood() && !isClosed && (writesEachFault || isNew)) {
            writeFault(result);
            code = codeOf(result);
        }
        isInFault = !result.isGood() || (isInFault && !isOver);
        if (isOver || (gone > 0 && (writesEachFault || !isInFault))) {
            SafeLog.info(LogEvent.OBJECT_PURGE_ENDED, count(gone));
            gone = 0;
        }
    }

    private static void writeFault(PurgeResult result) {
        NumberField count = count(result.faults());
        Field[] fields =
                codeOf(result)
                        .map(found ->
                                new Field[] {
                                    count, new CodeField(CodeField.Name.FAILURE_CODE, found)
                                })
                        .orElseGet(() -> new Field[] {count});
        SafeLog.error(LogEvent.OBJECT_PURGE_FAILED, result.first(), fields);
    }

    private static Optional<StoreFault> codeOf(PurgeResult result) {
        return result.first() instanceof ObjectStoreException e
                ? Optional.of(e.fault())
                : Optional.empty();
    }

    private static NumberField count(long number) {
        return new NumberField(NumberField.Name.COUNT, number);
    }
}
