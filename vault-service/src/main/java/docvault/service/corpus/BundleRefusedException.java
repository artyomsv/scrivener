package docvault.service.corpus;

/** A bundle was not written or not read. */
public final class BundleRefusedException extends RuntimeException {

    /** Why. No reason says more, because a damaged file can hold any text. */
    public enum Reason {
        /** The file or its unpacked text is over the limit. */
        TOO_LARGE,

        /** Another hash, a broken file, or another form. */
        DAMAGED
    }

    private static final long serialVersionUID = 1L;

    private final Reason reason;

    BundleRefusedException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
