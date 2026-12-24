package docvault.text;

/** The search text is empty or too long. The message never holds the text. */
public final class SearchTextRefused extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** The field codes of README, section 11, that a search text can get. */
    public enum Reason {
        REQUIRED("required"),
        TOO_LONG("too_long");

        private final String code;

        Reason(String code) {
            this.code = code;
        }

        public String code() {
            return code;
        }
    }

    private final Reason reason;

    SearchTextRefused(Reason reason) {
        super(reason.code());
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
