package docvault.service.deletion;

import docvault.service.log.CodeField;
import docvault.service.log.Field;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.SafeLog;
import docvault.service.storage.ObjectStoreException;

/** What one round of {@link ObjectPurge} did. */
final class PurgeResult {

    private long gone;
    private long faults;
    private RuntimeException first;

    void addGone(long files) {
        gone += files;
    }

    void add(RuntimeException fault) {
        faults++;
        if (first == null) {
            first = fault;
        }
    }

    boolean isGood() {
        return faults == 0;
    }

    /**
     * Only numbers and codes.
     *
     * @param isClosed the end of the service cuts a call, and that is no fault
     */
    void write(boolean isClosed) {
        if (gone > 0) {
            SafeLog.info(LogEvent.OBJECT_PURGE_ENDED, count(gone));
        }
        if (faults > 0 && !isClosed) {
            Field[] fields =
                    first instanceof ObjectStoreException e
                            ? new Field[] {
                                count(faults), new CodeField(CodeField.Name.FAILURE_CODE, e.fault())
                            }
                            : new Field[] {count(faults)};
            SafeLog.error(LogEvent.OBJECT_PURGE_FAILED, first, fields);
        }
    }

    private static NumberField count(long number) {
        return new NumberField(NumberField.Name.COUNT, number);
    }
}
