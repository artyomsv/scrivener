package docvault.service.vault;

/** What a key change makes new (README, section 9.3). */
public enum KeyChangeKind {
    /** A new vault key. The data keys stay the same. */
    RELOCK,
    /** After a lost or stolen method: new data keys too. */
    REENCRYPT
}
