package docvault.service.vault;

import java.util.Locale;

/**
 * A key change cannot go on. The transaction is rolled back, so the old vault key and all rows stay
 * (docs/spec/01, section 16.1).
 */
final class KeyChangeStop extends RuntimeException {

    /** For the log. The operator needs it for the runbook. */
    enum Reason {
        /** The key in memory did not write the list of the methods. It is perhaps a wrong one. */
        METHOD_LIST_DAMAGED,

        /** Only the user can repair it, so the vault stays open. */
        VAULT_CONTENT_DAMAGED,

        /** A row was read back, and it was not as it was written. */
        NOT_AS_WRITTEN,

        /** The stored old vault key is not the one in memory. */
        OLD_KEY_DIFFERS,

        /** More rows without the new epoch than one step can take, also after a second try. */
        TOO_MANY_OLD_ROWS,

        TOO_MANY_BAD_ROWS,

        /** A newer build wrote it. */
        UNKNOWN_FORMAT,

        /** The database still has rows that the last step did not see. */
        ROWS_LEFT;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private static final long serialVersionUID = 1;

    private final Reason reason;

    KeyChangeStop(Reason reason) {
        super(reason.toString());
        this.reason = reason;
    }

    Reason reason() {
        return reason;
    }
}
