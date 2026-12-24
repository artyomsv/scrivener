package docvault.text;

/** The kinds of apostrophe, hyphen and mark that the text rules treat as one. */
final class Signs {

    static final char SOFT_HYPHEN = '\u00AD';

    /** Grave, acute, four quotes, prime, two letters that look like an apostrophe. */
    static final String APOSTROPHES = "'`\u00B4\u2018\u2019\u201A\u201B\u2032\u02BC\u02BB\uFF07";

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

    /** A sign that nobody sees on the paper: format and control signs, and choices of a shape. */
    static boolean isShapeless(int codePoint) {
        int type = Character.getType(codePoint);
        return type == Character.FORMAT
                || (type == Character.CONTROL && !Character.isWhitespace(codePoint))
                || (codePoint >= 0xFE00 && codePoint <= 0xFE0F)
                || (codePoint >= 0xE0100 && codePoint <= 0xE01EF)
                || codePoint == 0x034F;
    }

    /** The text can be cut here. The end of the text is such a place too. */
    static boolean startsCharacter(String text, int place) {
        return place == text.length()
                || (!Character.isLowSurrogate(text.charAt(place))
                        && !isMark(text.codePointAt(place)));
    }

    /** A mark that belongs to the character before it, for example the two dots of an umlaut. */
    static boolean isMark(int codePoint) {
        int type = Character.getType(codePoint);
        return type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK;
    }
}
