package docvault.service.vault;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * An unlock method as its user sees it (docs/spec/03, section 9). A field without a value is not in
 * the JSON. The label and the number of a recovery key are locked, so they come with the open
 * vault.
 *
 * @param contentDamaged true when the label and the number cannot be opened, else not in the JSON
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
        Boolean contentDamaged) {

    /** For a closed vault, or for a method that has no locked content yet. */
    static MethodView of(StoredMethod method) {
        return of(method, null, null, null);
    }

    static MethodView of(StoredMethod method, UnlockMethodContentV1 content) {
        return of(method, content.label().orElse(null), content.keyNumber().orElse(null), null);
    }

    /**
     * With its label, when the map of the open vault has one.
     *
     * @param known an empty content is a damaged one
     */
    static MethodView of(
            StoredMethod method, Map<MethodId, Optional<UnlockMethodContentV1>> known) {
        if (!known.containsKey(method.id())) {
            return of(method);
        }
        return known.get(method.id())
                .map(content -> of(method, content))
                .orElseGet(() -> of(method, null, null, true));
    }

    private static MethodView of(
            StoredMethod method, String label, Integer keyNumber, Boolean contentDamaged) {
        return new MethodView(
                method.id().value(),
                method.kind(),
                method.state(),
                method.createdAt(),
                method.lastUsedAt().orElse(null),
                label,
                keyNumber,
                contentDamaged);
    }

    @Override
    public String toString() {
        return "MethodView[" + id + "]";
    }
}
