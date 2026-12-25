package docvault.service.vault;

import com.fasterxml.jackson.annotation.JsonInclude;
import docvault.service.vault.dao.VaultRow;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The vault as its user sees it (docs/spec/03, section 9). A field without a value is not in the
 * JSON. The name, the place and the persons are locked, so they come with the open vault.
 *
 * @param keyChange the newest one, also when it is finished
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(requiredProperties = {"id", "state", "version", "methods"})
public record VaultView(
        UUID id,
        VaultState state,
        int version,
        List<MethodView> methods,
        KeyChangeView keyChange) {

    static VaultView of(VaultRow vault, List<MethodView> methods, KeyChangeView keyChange) {
        return new VaultView(
                vault.ref().id().value(), vault.state(), vault.version(), methods, keyChange);
    }
}
