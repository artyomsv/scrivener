package docvault.service.log;

/** Which AI provider of the configuration a line is about. */
public record ProviderField(Name name, ProviderId id) implements Field {

    public enum Name {
        PROVIDER("provider");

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
