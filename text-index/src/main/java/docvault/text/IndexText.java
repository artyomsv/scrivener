package docvault.text;

/** The texts with index fields of their own (part 05, section 14.2). */
public enum IndexText {
    /** The text of a page entry. */
    PAGE("", 1),
    /** The name in a document entry. */
    NAME("name_", 2),
    /** The issuer in a document entry. */
    ISSUER("issuer_", 2);

    private final String prefix;
    private final int weight;

    IndexText(String prefix, int weight) {
        this.prefix = prefix;
        this.weight = weight;
    }

    /** The name of the Lucene field that holds this text in the given form. */
    public String fieldName(IndexField field) {
        return prefix + field.fieldName();
    }

    /** A match in this text counts this many times (part 05, section 16.1). */
    int weight() {
        return weight;
    }
}
