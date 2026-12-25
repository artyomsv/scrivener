package docvault.service.vault;

/** The stored state of a vault (docs/spec/README, section 9.1). */
public enum VaultState {
    SETUP,
    ACTIVE,
    CLOSING
}
