package docvault.service.vault;

import docvault.service.log.AlarmKind;
import docvault.service.log.CodeField;
import docvault.service.log.IdField;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.RecordField;
import docvault.service.log.RecordType;
import docvault.service.log.SafeLog;
import docvault.service.log.TimeField;
import docvault.service.vault.KeyChangeMemory.Phase;
import java.time.Duration;

/** The lines of a key change. They name data keys by their random IDs, and never a vault. */
final class KeyChangeLog {

    private KeyChangeLog() {}

    /**
     * One line for each row that nobody could open.
     *
     * @param most of one run. After it, only the number of the others is in the log
     */
    static void tellRows(KeyChangeStep step, int most) {
        KeyChangeMemory memory = step.memory();
        int hidden = 0;
        for (LockedDataKey row : step.alarms()) {
            if (memory.lines < most) {
                memory.lines++;
                SafeLog.warn(
                        LogEvent.SECURITY_ALARM,
                        code(AlarmKind.OLD_ROW_UNREADABLE),
                        id(row),
                        type(row));
            } else {
                hidden++;
            }
        }
        for (LockedDataKey row : step.unknown()) {
            if (memory.lines < most) {
                memory.lines++;
                SafeLog.error(LogEvent.RECORD_FORMAT_UNKNOWN, null, type(row), id(row));
            } else {
                hidden++;
            }
        }
        if (hidden > 0) {
            SafeLog.warn(
                    LogEvent.SECURITY_ALARM, code(AlarmKind.OLD_ROW_UNREADABLE), count(hidden));
        }
    }

    static void tellStep(Phase phase, int rows, Duration time) {
        SafeLog.info(
                LogEvent.KEY_CHANGE_STEP_ENDED,
                new CodeField(CodeField.Name.STEP, phase),
                count(rows),
                new TimeField(TimeField.Name.DURATION_MS, time));
    }

    static void tellStop(KeyChangeStop.Reason reason) {
        SafeLog.error(LogEvent.KEY_CHANGE_STOPPED, null, code(reason));
        alarm();
    }

    static void alarm() {
        SafeLog.warn(LogEvent.SECURITY_ALARM, code(AlarmKind.KEY_CHANGE_STOPPED));
    }

    private static CodeField code(Enum<?> code) {
        return new CodeField(CodeField.Name.FAILURE_CODE, code);
    }

    private static NumberField count(int rows) {
        return new NumberField(NumberField.Name.COUNT, rows);
    }

    private static IdField id(LockedDataKey row) {
        return new IdField(IdField.Name.DATA_KEY_ID, row.id());
    }

    private static RecordField type(LockedDataKey row) {
        return new RecordField(
                RecordField.Name.RECORD_TYPE, new RecordType(row.name().recordType()));
    }
}
