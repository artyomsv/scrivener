package docvault.service.vault;

import java.util.List;

/** What this browser has of the vault. */
enum VaultAccess {
    /** The vault is in SETUP, and no method was enrolled yet. So there is no vault key. */
    NO_KEY_YET,
    LOCKED,
    OPEN;

    static VaultAccess of(boolean isOpen, VaultState state, List<UnlockMethod> methods) {
        return isOpen ? OPEN : withoutSession(state, methods);
    }

    /** For a browser without a vault session. */
    static VaultAccess withoutSession(VaultState state, List<UnlockMethod> methods) {
        boolean hasKey =
                state != VaultState.SETUP
                        || methods.stream()
                                .anyMatch(method -> method.state() != MethodState.UNTESTED);
        return hasKey ? LOCKED : NO_KEY_YET;
    }
}
