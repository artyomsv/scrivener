package docvault.service.account;

import docvault.service.vault.VaultState;
import java.util.Optional;

/**
 * What the page shows first (docs/spec/README, section 9.1). It is calculated and never stored. The
 * state OPEN comes with the vault session.
 */
public enum AppState {
    ANONYMOUS,
    NO_VAULT,
    SETUP,
    LOCKED,
    CLOSING;

    /** For a person with a login. */
    static AppState of(UserState user, Optional<VaultState> vault) {
        if (user == UserState.CLOSING) {
            return CLOSING;
        }
        return vault.map(AppState::of).orElse(NO_VAULT);
    }

    private static AppState of(VaultState vault) {
        return switch (vault) {
            case SETUP -> SETUP;
            case ACTIVE -> LOCKED;
            case CLOSING -> CLOSING;
        };
    }
}
