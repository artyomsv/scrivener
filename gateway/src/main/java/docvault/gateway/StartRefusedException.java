package docvault.gateway;

/** A start value is missing, unknown or wrong. It holds the name of the value, never the value. */
final class StartRefusedException extends Exception {

    private static final long serialVersionUID = 1L;

    static final String LISTEN_ADDRESS = "listen_address";

    private final String value;

    /** The cause is not kept on purpose: its message can hold the value. */
    StartRefusedException(String value) {
        super("Wrong start value: " + value);
        this.value = value;
    }

    String value() {
        return value;
    }
}
