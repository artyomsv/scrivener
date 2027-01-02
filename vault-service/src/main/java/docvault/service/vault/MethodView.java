package docvault.service.vault;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * An unlock method as its user sees it (docs/spec/03, section 9). A field without a value is not in
 * the JSON. The label and the number of a recovery key are locked, so they come with the open
 * vault.
 *
 * @param contentDamaged true when the label and the number cannot be opened, else not in the JSON
 * @param oldKeyMissing true when the vault key for the label and the number is gone. Then nobody
 *     may write them again. Never together with contentDamaged
 * @param afterRestore only in the answer of GET /api/vault, and only for a method that its user had
 *     removed before a restore brought it back
 */
// holds content
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(requiredProperties = {"id", "kind", "state", "createdAt"})
public record MethodView(
        UUID id,
        MethodKind kind,
        MethodState state,
        Instant createdAt,
        Instant lastUsedAt,
        String label,
        Integer keyNumber,
        Boolean contentDamaged,
        Boolean oldKeyMissing,
        RestoredUse afterRestore) {

    /** For a closed vault, or for a method that has no locked content yet. */
    static MethodView of(StoredMethod method) {
        return of(method, null, null, null, null);
    }

    static MethodView of(StoredMethod method, UnlockMethodContentV1 content) {
        return of(
                method, content.label().orElse(null), content.keyNumber().orElse(null), null, null);
    }

    /**
     * With its label, when the map of the open vault has one.
     *
     * @param known an empty content is one that does not open
     */
    static MethodView of(
            StoredMethod method, Map<MethodId, OpenedRecord<UnlockMethodContentV1>> known) {
        OpenedRecord<UnlockMethodContentV1> label = known.get(method.id());
        if (label == null) {
            return of(method);
        }
        boolean isMissing = label.isOldKeyMissing();
        return label.content()
                .map(content -> of(method, content))
                .orElseGet(() ->
                        of(method, null, null, isMissing ? null : true, isMissing ? true : null));
    }

    private static MethodView of(
            StoredMethod method,
            String label,
            Integer keyNumber,
            Boolean contentDamaged,
            Boolean oldKeyMissing) {
        return new MethodView(
                method.id().value(),
                method.kind(),
                method.state(),
                method.createdAt(),
                method.lastUsedAt().orElse(null),
                label,
                keyNumber,
                contentDamaged,
                oldKeyMissing,
                null);
    }

    /** The same with the word about a restore, or null. */
    MethodView with(RestoredUse use) {
        return new MethodView(
                id,
                kind,
                state,
                createdAt,
                lastUsedAt,
                label,
                keyNumber,
                contentDamaged,
                oldKeyMissing,
                use);
    }

    @Override
    public String toString() {
        return "MethodView[" + id + "]";
    }
}
