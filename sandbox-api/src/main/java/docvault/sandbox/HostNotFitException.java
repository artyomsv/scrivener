package docvault.sandbox;

/** This host or cluster cannot hold units. The runner stays BLOCKED and shows the code. */
public final class HostNotFitException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** The fixed reasons. */
    public enum Code {
        NOT_REACHABLE,
        ENGINE_TOO_OLD,
        WRONG_RIGHTS,
        CLUSTER_RULES_MISSING
    }

    private final Code code;

    public HostNotFitException(Code code) {
        super(code.name());
        this.code = code;
    }

    public HostNotFitException(Code code, Throwable cause) {
        super(code.name(), cause);
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
