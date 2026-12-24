package docvault.service.log;

public record NumberField(Name name, long number) implements Field {

    public enum Name {
        STATUS("status"),
        ATTEMPT("attempt"),
        COUNT("count"),
        BYTES("bytes");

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
