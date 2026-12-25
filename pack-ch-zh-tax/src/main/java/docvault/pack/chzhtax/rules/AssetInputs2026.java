package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.LineInputs.line;

import java.util.List;

/** The inputs of the forms 340 and 355 and of the assets on form 300. */
final class AssetInputs2026 {

    private static final String BANK = "bank_tax_statement";
    private static final String INTEREST = "bank_interest_statement";

    private AssetInputs2026() {}

    static List<LineInputs> securitiesAndDebts() {
        return List.of(
                line("securities", 400)
                        .paper(BANK, "tax_value_total")
                        .paper(INTEREST, "tax_value")
                        .build(),
                line("securities", 539)
                        .paper(BANK, "income_a")
                        .paper(INTEREST, "interest_gross")
                        .paper(INTEREST, "withholding_tax")
                        .build(),
                line("securities", 542)
                        .paper(BANK, "income_b")
                        .paper(INTEREST, "interest_gross")
                        .paper(INTEREST, "withholding_tax")
                        .build(),
                line("securities", 150).lines("securities", 539, 542).build(),
                line("securities", 540)
                        .paper(BANK, "withholding_claim")
                        .paper(INTEREST, "withholding_tax")
                        .lines("securities", 539)
                        .build(),
                line("debts", 3200)
                        .paper(BANK, "debt_total")
                        .paper("debt_statement", "debt")
                        .build(),
                line("debts", 3201)
                        .paper(BANK, "debt_interest")
                        .paper("debt_statement", "interest")
                        .build());
    }

    static List<LineInputs> assets() {
        String section = "assets";
        return List.of(
                line(section, 400).lines("securities", 400).build(),
                line(section, 404).entries("cash_and_metals").build(),
                line(section, 406).paper("life_insurance_value", "tax_value").build(),
                line(section, 412).entries("vehicle_value").build(),
                line(section, 416).entries("other_assets").build(),
                line(section, 460)
                        .answers("complete_assets", "full_year_zurich")
                        .lines(Inputs2026.linesBefore(section, "460"))
                        .build(),
                line(section, 470).lines("debts", 3200).build(),
                line(section, 490)
                        .answers("complete_assets", "full_year_zurich")
                        .lines(section, 460, 470)
                        .build());
    }
}
