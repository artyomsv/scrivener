package docvault.service.document;

import docvault.service.content.RecordFormat;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.RecordField;
import docvault.service.log.RecordType;
import docvault.service.log.SafeLog;

/** Counts the records of one type that a list could not open, for one line in the log. */
final class DamagedRecords {

    private final RecordType type;
    private int count;

    DamagedRecords(RecordFormat<?> format) {
        this.type = new RecordType(format.recordType());
    }

    void add() {
        count++;
    }

    /** The log names no document and no upload (docs/spec/09, section 16.1). */
    void report() {
        if (count > 0) {
            SafeLog.warn(
                    LogEvent.RECORD_CONTENT_DAMAGED,
                    new RecordField(RecordField.Name.RECORD_TYPE, type),
                    new NumberField(NumberField.Name.COUNT, count));
        }
    }
}
