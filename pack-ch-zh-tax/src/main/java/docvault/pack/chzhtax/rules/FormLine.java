package docvault.pack.chzhtax.rules;

/**
 * One field of the official form (docs/spec/07, 10.1). A line with two columns is two of them, with
 * the same name.
 *
 * @param code the code that the form prints, or a short ID for a line without one
 * @param column BOTH if the form has only one column there
 * @param number the number of the line, or an empty text if the form prints none
 */
record FormLine(String section, String code, Column column, String number, String name, Kind kind) {

    enum Kind {
        NORMAL,
        /** docs/spec/07, 10.4. */
        TOTAL,
        /** The pack knows the line and has no rule for it. */
        OPEN
    }

    String id() {
        return switch (column) {
            case STATE -> nameKey() + ".state";
            case FEDERAL -> nameKey() + ".federal";
            case BOTH -> nameKey();
        };
    }

    /** With the section, because the form has the same code in two places, for example 220. */
    String place() {
        return section + "." + code;
    }

    String nameKey() {
        return "ch-zh-tax.line." + place();
    }

    boolean hasCode() {
        return code.matches("\\d+");
    }

    String originalName() {
        String start = number.isEmpty() ? name : number + " " + name;
        return hasCode() ? start + " (" + code + ")" : start;
    }
}
