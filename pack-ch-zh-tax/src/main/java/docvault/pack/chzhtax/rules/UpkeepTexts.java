package docvault.pack.chzhtax.rules;

import java.util.Map;

/** The notes about the upkeep of a child (rule C30), and the German texts. */
final class UpkeepTexts {

    static final String WHICH_ADULT = "ch-zh-tax.note.child_which_adult";
    static final String ADULT_MEANS = "ch-zh-tax.note.child_adult_means";

    static final Map<String, String> GERMAN =
            Map.of(
                    "ch-zh-tax.own.child_upkeep",
                    "Eigenes oder adoptiertes Kind. Unter 18 Jahren: Haben Sie die elterliche"
                            + " Sorge oder Obhut, und sorgen Sie für seinen Unterhalt? Ab 18 Jahren:"
                            + " Zahlen Sie seinen Unterhalt zur Hauptsache, weil es ihn nicht selbst"
                            + " zahlen kann?",
                    WHICH_ADULT,
                    "Prüfen: Nicht alle volljährigen Kinder sind in Erstausbildung, und Sie zahlen"
                            + " nicht für alle. Es ist offen, für welches Kind der Abzug gilt.",
                    ADULT_MEANS,
                    "Kein Abzug für ein volljähriges Kind, das selbst für sich sorgen kann. Der"
                            + " Kanton nimmt das an ab CHF 25'000 steuerbarem Einkommen oder"
                            + " CHF 100'000 liquidem Vermögen.");

    private UpkeepTexts() {}
}
