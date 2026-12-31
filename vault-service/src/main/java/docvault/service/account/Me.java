package docvault.service.account;

import com.fasterxml.jackson.annotation.JsonInclude;
import docvault.service.web.Language;
import java.time.Instant;
import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The answer of GET /api/me (docs/spec/03, section 9). A field without a value is not in the JSON.
 *
 * @param loginMark only with a login. A renewal of the token and a fresh login keep it, another
 *     login or another person has another one
 * @param loginEndsAt only with a login. No session of the vault lasts longer, also not after a new
 *     unlock. The login itself can end before
 * @param idleEndsAt only with a vault session of this browser, as the next one
 */
// holds content
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(requiredProperties = {"appState", "roles", "version"})
public record Me(
        AppState appState,
        List<Role> roles,
        Language language,
        String loginMark,
        Instant loginEndsAt,
        String name,
        String email,
        Instant idleEndsAt,
        Instant totalEndsAt,
        String version) {

    static Me anonymous(String version) {
        return new Me(
                AppState.ANONYMOUS,
                List.of(),
                null,
                null,
                Instant.EPOCH,
                null,
                null,
                null,
                null,
                version);
    }

    @Override
    public String toString() {
        return "Me";
    }
}
