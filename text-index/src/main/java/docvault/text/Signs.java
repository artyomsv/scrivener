package docvault.text;

/** The kinds of apostrophe, hyphen and mark that the text rules treat as one. */
final class Signs {

    static final char SOFT_HYPHEN = '\u00AD';

    /** Grave, acute, four quotes, prime, two letters that look like an apostrophe. */
    private static final String APOSTROPHES =
            "'`\u00B4\u2018\u2019\u201A\u201B\u2032\u02BC\u02BB\uFF07";

    /** Hyphens, dashes, the minus sign and the wide and small forms. */
    private static final String HYPHENS =
            "-\u2010\u2011\u2012\u2013\u2014\u2015\u2212\u2043\uFE58\uFE63\uFF0D";

    private Signs() {}

    static boolean isApostrophe(int codePoint) {
        return APOSTROPHES.indexOf(codePoint) >= 0;
    }

    static boolean isHyphen(int codePoint) {
        return HYPHENS.indexOf(codePoint) >= 0;
    }

    /** A mark that belongs to the character before it, for example the two dots of an umlaut. */
    static boolean isMark(int codePoint) {
        int type = Character.getType(codePoint);
        return type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK;
    }
}
