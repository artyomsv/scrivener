package docvault.pack.chzhtax.rules;

import docvault.pack.chzhtax.rules.FormLine.Kind;

/** A column of a list in the form that has one entry for each paper (docs/spec/07, 10.2). */
enum ListColumn {
    TAX_VALUE("securities", "tax_value", "Steuerwert", "400", "400"),
    INCOME_A(
            "securities",
            "income_a",
            "Bruttoertrag A, Werte mit Verrechnungssteuerabzug",
            "539",
            "400"),
    INCOME_B(
            "securities",
            "income_b",
            "Bruttoertrag B, Werte ohne Verrechnungssteuerabzug",
            "542",
            "400"),
    DEBT("debts", "debt", "Schuld am 31. Dezember", "3200", "3200"),
    DEBT_INTEREST("debts", "interest", "Schuldzinsen", "3201", "3200"),
    INSURANCE("assets", "insurance", "Steuerwert der Versicherung", "406", "406");

    private final String section;
    private final String shortId;
    private final String name;
    private final String total;
    private final String before;

    ListColumn(String section, String shortId, String name, String total, String before) {
        this.section = section;
        this.shortId = shortId;
        this.name = name;
        this.total = section + "." + total;
        this.before = section + "." + before;
    }

    FormLine line() {
        return new FormLine(section, shortId, Column.BOTH, "", name, Kind.NORMAL);
    }

    boolean goesTo(FormLine formLine) {
        return formLine.place().equals(total);
    }

    /** All columns of one paper stand together, before the first line of the totals. */
    boolean standsBefore(FormLine formLine) {
        return formLine.place().equals(before);
    }

    String totalId() {
        return "ch-zh-tax.line." + total;
    }
}
