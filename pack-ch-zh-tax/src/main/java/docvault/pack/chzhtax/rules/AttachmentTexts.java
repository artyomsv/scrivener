package docvault.pack.chzhtax.rules;

import java.util.Map;

/** The German names of the papers for the canton. T-PAC-08 compares them with the UI. */
final class AttachmentTexts {

    /** No text says that the list is complete. */
    static final Map<String, String> GERMAN =
            Map.ofEntries(
                    text("att.salary", "Lohnausweise"),
                    text("att.allowances", "Bescheinigungen über Taggelder und Familienzulagen"),
                    text("att.pillar3a", "Bescheinigungen über Beiträge an die Säule 3a"),
                    text("att.pension_fund", "Bescheinigungen über Beiträge an die 2. Säule"),
                    text("att.bank", "eSteuerauszug der Bank für den Import"),
                    text("att.bank_other", "Weitere Bankbelege"),
                    text("att.childcare_list", "Aufstellung der Kinderbetreuungskosten"),
                    text("att.health_list", "Aufstellung der Krankheits- und Unfallkosten"),
                    text("att.education", "Belege zu Aus- und Weiterbildungskosten"),
                    text("att.donations_list", "Aufstellung der Zuwendungen"),
                    text("att.job_costs_list", "Aufstellung der effektiven Berufskosten"),
                    text("att.debts", "Belege zu den Schulden"),
                    text("att.life_insurance", "Bescheinigungen über Lebensversicherungen"),
                    text(
                            "note.attachments",
                            "Diese Liste kann unvollständig sein. ZHprivateTax entscheidet, welche"
                                    + " Belege nötig sind."));

    private AttachmentTexts() {}

    private static Map.Entry<String, String> text(String shortKey, String text) {
        return Map.entry("ch-zh-tax." + shortKey, text);
    }
}
