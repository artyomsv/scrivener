package docvault.service.log;

/** Which pack a line is about. */
public record PackField(Name name, PackId id) implements Field {

    public enum Name {
        PACK_ID("packId");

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
        return id.text();
    }
}
