package docvault.service.log;

/** What the log says about a fault of the database: never a value and never a statement. */
public record SqlField(Name name, SqlName text) implements Field {

    public enum Name {
        SQL_STATE("sqlState"),
        CONSTRAINT("constraint");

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
    public String value() {
        return text.text();
    }
}
