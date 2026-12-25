package docvault.service.account;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * The answer of GET /api/me (docs/spec/03, section 9). A field without a value is not in the JSON.
 * The end times come with the vault session.
 */
// holds content
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Me(
        AppState appState,
        List<String> roles,
        String language,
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
