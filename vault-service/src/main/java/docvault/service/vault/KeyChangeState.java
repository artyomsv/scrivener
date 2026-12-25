package docvault.service.vault;

/** How far a key change is (README, section 9.3). */
public enum KeyChangeState {
    KEY_CHANGED,
    RELOCKING,
    REENCRYPTING,
    DONE
}
