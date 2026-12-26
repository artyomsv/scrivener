package docvault.service.vault;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * An unlock method as its user sees it (docs/spec/03, section 9). A field without a value is not in
 * the JSON. The label and the number of a recovery key are locked, so they come with the open
 * vault.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(requiredProperties = {"id", "kind", "state", "createdAt"})
public record MethodView(
        UUID id, MethodKind kind, MethodState state, Instant createdAt, Instant lastUsedAt) {

    static MethodView of(StoredMethod method) {
        return new MethodView(
                method.id().value(),
                method.kind(),
                method.state(),
                method.createdAt(),
                method.lastUsedAt().orElse(null));
    }
}
