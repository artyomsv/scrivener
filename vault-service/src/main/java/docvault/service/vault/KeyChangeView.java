package docvault.service.vault;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A key change as the user sees it (docs/spec/03, section 9). A field without a value is not in the
 * JSON.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(requiredProperties = {"kind", "state", "doneRows", "totalRows", "startedAt"})
public record KeyChangeView(
        KeyChangeKind kind,
        KeyChangeState state,
        long doneRows,
        long totalRows,
        Instant startedAt,
        Instant finishedAt) {

    static KeyChangeView of(KeyChange change) {
        return new KeyChangeView(
                change.kind(),
                change.state(),
                change.doneRows(),
                change.totalRows(),
                change.startedAt(),
                change.finishedAt().orElse(null));
    }
}
