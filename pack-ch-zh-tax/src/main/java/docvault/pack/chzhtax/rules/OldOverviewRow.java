package docvault.pack.chzhtax.rules;

import docvault.pack.chzhtax.rules.Paper.Choice;
import java.util.List;
import java.util.Optional;

/** One section of the overview (docs/spec/07, section 9.1), with the papers that give its sum. */
record OldOverviewRow(String id, List<Part> parts) {

    static final String PENSION_PURCHASE = "pension_fund_purchase";

    /** In the order of the page. There is no net sum and no tax: the papers are not everything. */
    static final List<OldOverviewRow> ALL =
            List.of(
                    row("income_work", part("salary_certificate", "net_salary")),
                    row(
                            "income_allowances",
                            part("family_allowance", "amount").only(Inputs2026.PAID_DIRECTLY),
                            part("daily_allowance", "amount").only(Inputs2026.PAID_DIRECTLY)),
                    row(
                            "income_assets",
                            part("bank_tax_statement", "income_a", "income_b"),
                            part("bank_interest_statement", "interest_gross")),
                    row(
                            "deduction_provision",
                            part("pillar3a_certificate", "paid_ordinary", "paid_purchase"),
                            part(PENSION_PURCHASE, "amount")),
                    row("deduction_children", part("childcare_statement", "costs_total")),
                    row(
                            "deduction_health",
                            part("health_costs_overview", "own_share_total", "not_covered"),
                            part("medical_bill", "amount_total")
                                    .only(SubInputs2026.NOT_LISTED)
                                    .less(Less.always("amount_reimbursed"))),
                    row(
                            "deduction_other",
                            part("education_cost", "amount").less(Less.always("paid_by_others")),
                            part("donation_receipt", "amount")),
                    row(
                            "insurance",
                            part("health_premiums", "premiums_health", "premiums_accident")
                                    .less(
                                            new Less(
                                                    "premium_reduction",
                                                    List.of(Choice.no("reduction_included")),
                                                    /* isNeeded= */ false)),
                            part("insurance_premium", "amount")),
                    row(
                            "debt_interest",
                            part("debt_statement", "interest"),
                            part("bank_tax_statement", "debt_interest")),
                    row(
                            "assets",
                            part("bank_tax_statement", "tax_value_total"),
                            part("bank_interest_statement", "tax_value"),
                            part("life_insurance_value", "tax_value")),
                    row(
                            "debts",
                            part("debt_statement", "debt"),
                            part("bank_tax_statement", "debt_total")),
                    row(
                            "withholding_claim",
                            part("bank_tax_statement", "withholding_claim"),
                            part("bank_interest_statement", "withholding_tax")));

    OldOverviewRow {
        parts = List.copyOf(parts);
    }

    private static OldOverviewRow row(String id, Part... parts) {
        return new OldOverviewRow(id, List.of(parts));
    }

    private static Part part(String type, String... fields) {
        return new Part(type, List.of(fields), List.of(), Optional.empty());
    }

    /**
     * The amounts of one kind of paper.
     *
     * @param choices what the paper must say, so that its amounts belong to the section
     * @param less what comes off again
     */
    record Part(String type, List<String> fields, List<Choice> choices, Optional<Less> less) {

        Part {
            fields = List.copyOf(fields);
            choices = List.copyOf(choices);
        }

        Part only(Choice choice) {
            return new Part(type, fields, List.of(choice), less);
        }

        Part less(Less other) {
            return new Part(type, fields, choices, Optional.of(other));
        }
    }

    /**
     * An amount that makes the others of its paper smaller, for example a refund.
     *
     * @param choices what the paper must say, so that the amount comes off
     * @param isNeeded each paper must have it. Else only a paper that says something about it
     */
    record Less(String field, List<Choice> choices, boolean isNeeded) {

        Less {
            choices = List.copyOf(choices);
        }

        static Less always(String field) {
            return new Less(field, List.of(), /* isNeeded= */ true);
        }
    }
}
