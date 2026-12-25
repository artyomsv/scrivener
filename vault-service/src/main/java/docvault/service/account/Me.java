package docvault.service.account;

import com.fasterxml.jackson.annotation.JsonInclude;
import docvault.service.web.Language;
import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The answer of GET /api/me (docs/spec/03, section 9). A field without a value is not in the JSON.
 * The end times come with the vault session.
 */
// holds content
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(requiredProperties = {"appState", "roles", "version"})
public record Me(
        AppState appState,
        List<Role> roles,
        @Schema(implementation = Language.class) String language,
        String name,
        String email,
        String version) {

    static Me anonymous(String version) {
        return new Me(AppState.ANONYMOUS, List.of(), null, null, null, version);
    }

    @Override
    public String toString() {
        return "Me";
    }
}
