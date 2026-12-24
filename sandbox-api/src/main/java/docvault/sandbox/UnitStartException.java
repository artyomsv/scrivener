package docvault.sandbox;

import docvault.job.contract.FailureCode;

/** A unit did not start. Nothing of it is left. */
public final class UnitStartException extends Exception {

    private static final long serialVersionUID = 1L;

    /** The fixed reasons. */
    public enum Code {
        IMAGE,
        RESOURCES,
        GATEWAY,
        WALL_OPEN,
        WALL_NOT_PROVEN,
        RUNTIME;

        /** The end code of the attempt. */
        public FailureCode failureCode() {
            return switch (this) {
                case WALL_OPEN, WALL_NOT_PROVEN -> FailureCode.ISOLATION_NOT_PROVEN;
                case IMAGE, RESOURCES, GATEWAY, RUNTIME -> FailureCode.SANDBOX_START_FAILED;
            };
        }
    }

    private final Code code;

    public UnitStartException(Code code) {
        super(code.name());
        this.code = code;
    }

    public UnitStartException(Code code, Throwable cause) {
        super(code.name(), cause);
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
