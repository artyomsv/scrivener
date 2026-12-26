package docvault.pack.chzhtax.rules;

import java.util.Map;

/** The notes of the rules C13 and C24, and the German texts of these rules. */
final class EarnerTexts {

    static final String INTEREST_LIMIT = "ch-zh-tax.note.debt_interest_limit";
    static final String INTEREST_PRIVATE = "ch-zh-tax.note.debt_interest_private";
    static final String LOWER_UNCLEAR = "ch-zh-tax.note.two_earners_unclear";

    static final Map<String, String> GERMAN =
            Map.of(
                    INTEREST_LIMIT,
                    "Die Schuldzinsen sind höher als der Grenzbetrag. Mit Liegenschaften kann er"
                            + " höher sein. Bitte prüfen.",
                    INTEREST_PRIVATE,
                    "Nur private Schuldzinsen. Kein Abzug hier für Amortisationen, Leasingraten und"
                            + " Baurechtszinsen.",
                    LOWER_UNCLEAR,
                    "Das niedrigere Erwerbseinkommen ist nicht klar, und davon hängt der Abzug ab."
                            + " Möglich sind: Taggelder oder Familienzulagen, ein Einkauf in die"
                            + " Säule 3a, ein Einkauf in die Pensionskasse ohne Person, oder"
                            + " selbständige Arbeit, auch gemeinsam. Bitte prüfen.",
                    "ch-zh-tax.step.debt_interest_limit",
                    "Grenzbetrag: Einkünfte aus Vermögen und der feste Betrag",
                    "ch-zh-tax.step.two_earners_income",
                    "Erwerbseinkommen einer Person",
                    "ch-zh-tax.step.two_earners_costs",
                    "Berufsauslagen und Vorsorge dieser Person",
                    "ch-zh-tax.step.two_earners_rest",
                    "Verbleibendes Erwerbseinkommen",
                    "ch-zh-tax.step.two_earners_lower",
                    "Das niedrigere der beiden, nicht unter 0",
                    "ch-zh-tax.step.two_earners_share",
                    "Anteil, mindestens der kleinste und höchstens der grösste Betrag");

    private EarnerTexts() {}
}
