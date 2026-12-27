package docvault.service.log;

/** Which kind of locked record a line is about. */
public record RecordField(Name name, RecordType type) implements Field {

    public enum Name {
        RECORD_TYPE("recordType");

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
        return type.text();
    }
}
