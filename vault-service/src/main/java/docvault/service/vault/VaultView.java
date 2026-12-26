package docvault.service.vault;

import com.fasterxml.jackson.annotation.JsonInclude;
import docvault.service.vault.dao.VaultRow;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The vault as its user sees it (docs/spec/03, section 9). A field without a value is not in the
 * JSON. The name, the place and the persons are locked, so only an open vault shows them.
 *
 * @param keyChange the newest one, also when it is finished
 * @param persons empty for an open vault without persons
 */
// holds content
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(requiredProperties = {"id", "state", "version", "methods"})
public record VaultView(
        UUID id,
        VaultState state,
        int version,
        List<MethodView> methods,
        KeyChangeView keyChange,
        String name,
        String jurisdiction,
        List<PersonView> persons) {

    /** What everybody with this login may see. */
    static VaultView closed(VaultRow vault, List<MethodView> methods, KeyChangeView keyChange) {
        return new VaultView(
                vault.ref().id().value(),
                vault.state(),
                vault.version(),
                methods,
                keyChange,
                null,
                null,
                null);
    }

    VaultView with(VaultContentV1 content) {
        return new VaultView(
                id,
                state,
                version,
                methods,
                keyChange,
                content.name().orElse(null),
                content.jurisdiction().orElse(null),
                content.persons().stream().map(PersonView::of).toList());
    }

    @Override
    public String toString() {
        return "VaultView[" + id + ", v" + version + "]";
    }
}
