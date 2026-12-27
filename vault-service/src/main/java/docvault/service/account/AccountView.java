package docvault.service.account;

import docvault.service.web.Language;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The settings and the state of the own account (docs/spec/03, section 9).
 *
 * @param monthLimitMicros what counts now, so never more than the maximum of the operator
 */
// holds content
@Schema(requiredProperties = {"language", "monthLimitMicros", "maxMonthLimitMicros", "state"})
public record AccountView(
        Language language, long monthLimitMicros, long maxMonthLimitMicros, UserState state) {

    @Override
    public String toString() {
        return "AccountView";
    }
}
