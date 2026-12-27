package docvault.service.account;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The state of an account (docs/spec/README, section 9.1). The page has an own type with the name
 * of this one, so the API uses another name.
 */
@Schema(name = "AccountState")
public enum UserState {
    ACTIVE,
    CLOSING
}
