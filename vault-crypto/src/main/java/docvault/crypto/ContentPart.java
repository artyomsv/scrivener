package docvault.crypto;

/** The parts of a record that hold content (README, section 17). */
public enum ContentPart {
    /** File, text or layout. */
    CONTENT("content"),
    VALUES("values");

    private final String text;

    ContentPart(String text) {
        this.text = text;
    }

    String text() {
        return text;
    }
}
