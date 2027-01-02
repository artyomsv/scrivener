package docvault.service.log;

/** What a person repeats to confirm the delete list. */
public record HashField(Name name, ListHash hash) implements Field {

    public enum Name {
        LIST_HASH("listHash");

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
        return hash.text();
    }
}
