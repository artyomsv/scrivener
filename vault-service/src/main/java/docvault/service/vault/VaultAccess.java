package docvault.service.vault;

import java.util.List;

/** What this browser has of the vault. */
enum VaultAccess {
    /** The vault is in SETUP, and no method was enrolled yet. So there is no vault key. */
    NO_KEY_YET,
    LOCKED,
    OPEN;

    /** For a browser without a vault session. No vault session exists yet, so this is each one. */
    static VaultAccess withoutSession(VaultState state, List<UnlockMethod> methods) {
        boolean hasKey =
                state != VaultState.SETUP
                        || methods.stream()
                                .anyMatch(method -> method.state() != MethodState.UNTESTED);
        return hasKey ? LOCKED : NO_KEY_YET;
    }
}
