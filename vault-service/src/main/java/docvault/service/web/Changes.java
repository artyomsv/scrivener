package docvault.service.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import docvault.service.account.AppState;
import docvault.service.db.ChangeKind;
import docvault.service.db.RecordChange;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The answer of GET /api/changes (docs/spec/03, section 12). A field without a value is not in the
 * JSON.
 *
 * @param cursor for the next request. The browser does not read it
 * @param reset true when the browser must read all its data again
 * @param idleEndsAt only with a vault session of this browser, as the next one
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(requiredProperties = {"cursor", "reset", "appState", "items"})
public record Changes(
        String cursor,
        boolean reset,
        AppState appState,
        Instant idleEndsAt,
        Instant totalEndsAt,
        List<Item> items) {

    /** Says only that a record changed. The browser reads the record again. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(
            name = "ChangeItem",
            requiredProperties = {"kind", "id"})
    public record Item(ChangeKind kind, UUID id, Integer version) {

        static Item of(RecordChange change) {
            return new Item(change.kind(), change.id(), change.version());
        }
    }
}
