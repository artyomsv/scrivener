package docvault.service.account;

import docvault.service.vault.VaultState;
import java.util.Optional;

/** What the page shows first (docs/spec/README, section 9.1). It is calculated and never stored. */
public enum AppState {
    ANONYMOUS,
    NO_VAULT,
    SETUP,
    LOCKED,

    /** Only in a browser with a vault session. The database alone does not give it. */
    OPEN,
    CLOSING;

    /** For a person with a login. */
    static AppState of(UserState user, Optional<VaultState> vault) {
        if (user == UserState.CLOSING) {
            return CLOSING;
        }
        return vault.map(AppState::of).orElse(NO_VAULT);
    }

    /** The same person in a browser with a vault session. A vault in SETUP stays there. */
    public AppState withSession() {
        return this == LOCKED ? OPEN : this;
    }

    private static AppState of(VaultState vault) {
        return switch (vault) {
            case SETUP -> SETUP;
            case ACTIVE -> LOCKED;
            case CLOSING -> CLOSING;
        };
    }
}
