package docvault.service.vault;

import docvault.service.content.RecordFormat;
import java.util.UUID;

/**
 * The next version of a locked record.
 *
 * @param version 1 for a new record
 */
// holds content
public record NewVersion<T>(RecordFormat<T> format, UUID recordId, int version, T content) {

    @Override
    public String toString() {
        return "NewVersion[" + recordId + ", v" + version + "]";
    }
}
