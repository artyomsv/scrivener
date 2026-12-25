package docvault.crypto;

/**
 * A locked value did not open. The reason is only for our own log and alarm. The message never says
 * more, because the difference between a wrong key and a wrong byte helps an attacker.
 */
public final class NotOpened extends Exception {

    /** The two reasons of part 01, section 5. */
    public enum Reason {
        /** The format version or the suite is not known. Nothing was tried. */
        UNKNOWN_FORMAT,
        /** Too short or too long, wrong tag, wrong check data or wrong key. */
        NOT_OPENED
    }

    private static final long serialVersionUID = 1L;

    private final Reason reason;

    NotOpened(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
