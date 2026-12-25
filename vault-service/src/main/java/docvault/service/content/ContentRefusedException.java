package docvault.service.content;

/**
 * An opened record is not what its writer makes. The user gets {@code internal_error}, and nothing
 * is written. The message and the cause never say more, because they could show the content.
 */
public final class ContentRefusedException extends RuntimeException {

    /** For our own log and alarm. */
    public enum Reason {
        /** Written by a newer build (part 02, section 10). */
        UNKNOWN_VERSION,
        /** Wrong padding, no JSON, or another field than the form has. */
        DAMAGED
    }

    private static final long serialVersionUID = 1L;

    private final Reason reason;

    public ContentRefusedException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
