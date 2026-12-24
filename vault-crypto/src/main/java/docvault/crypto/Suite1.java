package docvault.crypto;

/** Suite 1 of part 01, section 3. */
public final class Suite1 {

    /** The name of the session row in the database. */
    public byte[] sessionLookupId(KeyBytes sessionSecret) {
        return Derivations.sessionLookupId(sessionSecret);
    }

    /** The key for the copy of the vault key in the session row. The caller closes it. */
    public KeyBytes sessionLockKey(KeyBytes sessionSecret) {
        return Derivations.sessionLockKey(sessionSecret);
    }
}
