package docvault.service.document;

import docvault.service.content.RecordFormat;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.RecordField;
import docvault.service.log.RecordType;
import docvault.service.log.SafeLog;
import docvault.service.vault.OpenedRecord;

/** Counts the records of one type that did not open in a request, for the log. */
final class DamagedRecords {

    private final RecordType type;
    private int damaged;
    private int withoutKey;

    DamagedRecords(RecordFormat<?> format) {
        this.type = new RecordType(format.recordType());
    }

    /** Counts only a record that did not open. */
    <T> OpenedRecord<T> seen(OpenedRecord<T> record) {
        damaged += record.isDamaged() ? 1 : 0;
        withoutKey += record.isOldKeyMissing() ? 1 : 0;
        return record;
    }

    /** The log names no document and no upload (docs/spec/09, section 16.1). */
    void report() {
        report(LogEvent.RECORD_CONTENT_DAMAGED, damaged);
        report(LogEvent.OLD_KEY_MISSING, withoutKey);
    }

    private void report(LogEvent event, int count) {
        if (count > 0) {
            SafeLog.warn(
                    event,
                    new RecordField(RecordField.Name.RECORD_TYPE, type),
                    new NumberField(NumberField.Name.COUNT, count));
        }
    }
}
