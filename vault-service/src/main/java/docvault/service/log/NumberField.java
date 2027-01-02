package docvault.service.log;

public record NumberField(Name name, long number) implements Field {

    public enum Name {
        STATUS("status"),
        ATTEMPT("attempt"),

        /** A rule for packs of the specification README, section 16. */
        RULE("rule"),
        COUNT("count"),

        /**
         * The files of a bucket, those that no row names, and of these the ones old enough to go.
         */
        FILES("files"),
        WITHOUT_ROW("withoutRow"),
        DUE("due"),

        /** The files whose key has not our form. */
        OTHER_KEYS("otherKeys"),

        /** Files without a row whose wait has not begun, because too many wait already. */
        LEFT_OUT("leftOut"),
        BYTES("bytes"),

        /** The entries of the delete list whose target is in this database, and the others. */
        WITH_TARGET("withTarget"),
        WITHOUT_TARGET("withoutTarget");

        private final String key;

        Name(String key) {
            this.key = key;
        }
    }

    @Override
    public String key() {
        return name.key;
    }

    @Override
    public Long value() {
        return number;
    }
}
