package docvault.text;

import java.util.Locale;

/** The four index fields of a text (part 05, section 15.3). */
public enum IndexField {
    /** Folded words, for exact words and phrases. */
    WORD,
    /** Words without German endings, for other forms of a word. */
    STEM,
    /** Pieces of 3 characters, for parts of a word. */
    PART,
    /** Numbers in the normal form, for amounts. */
    NUMBER;

    private final String fieldName = name().toLowerCase(Locale.ROOT);

    public String fieldName() {
        return fieldName;
    }

    static IndexField of(String fieldName) {
        for (IndexField field : values()) {
            if (field.fieldName.equals(fieldName)) {
                return field;
            }
        }
        throw new IllegalArgumentException("no chain for this field");
    }
}
