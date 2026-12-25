package docvault.gateway;

/** An AI request breaks a rule of docs/spec/04, section 19.3. It says no name and no value. */
final class AiRefusedException extends Exception {

    private static final long serialVersionUID = 1L;

    enum Reason {
        FIELD,
        MODEL
    }

    private final Reason reason;

    /** There is no way to give a cause: its message can hold a part of the request. */
    private AiRefusedException(Reason reason) {
        super("Refused: " + reason);
        this.reason = reason;
    }

    static AiRefusedException field() {
        return new AiRefusedException(Reason.FIELD);
    }

    static AiRefusedException model() {
        return new AiRefusedException(Reason.MODEL);
    }

    Reason reason() {
        return reason;
    }
}
