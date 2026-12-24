package docvault.service.log;

/** The first 12 characters of the commit from which the image was built. */
public record CommitField(Name name, CommitId commit) implements Field {

    public enum Name {
        COMMIT("commit");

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
        return commit.shortForm();
    }
}
