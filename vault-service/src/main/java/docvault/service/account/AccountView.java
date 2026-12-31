package docvault.service.account;

import com.fasterxml.jackson.annotation.JsonInclude;
import docvault.service.deletion.AccountTask;
import docvault.service.web.Language;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The settings and the state of the own account (docs/spec/03, section 9).
 *
 * @param monthLimitMicros what counts now, so never more than the maximum of the operator
 * @param deletion only while a deletion waits or runs
 */
// holds content
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(requiredProperties = {"language", "monthLimitMicros", "maxMonthLimitMicros", "state"})
public record AccountView(
        Language language,
        long monthLimitMicros,
        long maxMonthLimitMicros,
        UserState state,
        AccountTask deletion) {

    @Override
    public String toString() {
        return "AccountView";
    }
}
