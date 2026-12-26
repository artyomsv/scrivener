package docvault.pack.chzhtax.rules;

import docvault.pack.chzhtax.rules.AttachmentRule.Kind;
import docvault.pack.chzhtax.rules.AttachmentRule.Need;
import docvault.pack.chzhtax.rules.Paper.Choice;
import java.util.List;
import java.util.Map;

/** The papers of docs/spec/07, section 14, in its order. */
final class Attachments2026 {

    private static final Choice IMPORT_FILE = Choice.yes("e_statement");

    static final List<AttachmentRule> ALL =
            List.of(
                    papers(
                            "salary",
                            Need.IF_USED,
                            List.of("income.100", "income.101", "income.102", "income.103"),
                            Kind.of("salary_certificate")),
                    papers(
                            "allowances",
                            Need.IF_USED,
                            List.of("income.140", "income.141", "income.142", "income.143"),
                            Kind.of("daily_allowance"),
                            Kind.of("family_allowance")),
                    papers(
                            "pillar3a",
                            Need.IF_USED,
                            List.of("deductions.260", "deductions.261", "deductions.264"),
                            Kind.of("pillar3a_certificate")),
                    papers(
                            "pension_fund",
                            Need.IF_USED,
                            List.of("deductions.280"),
                            Kind.of("pension_fund_purchase")),
                    papers(
                            "bank",
                            Need.WITH_PAPER,
                            List.of(),
                            Kind.of("bank_tax_statement", IMPORT_FILE)),
                    papers(
                            "bank_other",
                            Need.NEVER,
                            List.of(),
                            Kind.of("bank_tax_statement", IMPORT_FILE.opposite()),
                            Kind.of("bank_interest_statement")),
                    list(
                            "childcare_list",
                            List.of("deductions.376"),
                            PaperRows.each("childcare_statement", "costs_total")),
                    list(
                            "health_list",
                            List.of("income_total.320"),
                            PaperRows.each(
                                    "health_costs_overview", "own_share_total", "not_covered"),
                            PaperRows.each("medical_bill", "amount_total")
                                    .less("amount_reimbursed")
                                    .dated("invoice_date")
                                    .only(Choice.no("in_insurer_overview"))),
                    papers(
                            "education",
                            Need.NEVER,
                            List.of("deductions.292"),
                            Kind.of("education_cost")),
                    list(
                            "donations_list",
                            List.of("income_total.324"),
                            PaperRows.each("donation_receipt", "amount")
                                    .dated("date")
                                    .only(Inputs2026.CHARITY)),
                    ownCosts(
                            Map.of(
                                    "job_costs.213", "job_costs_actual_p1",
                                    "job_costs.217", "side_job_costs_actual_p1",
                                    "job_costs.233", "job_costs_actual_p2",
                                    "job_costs.237", "side_job_costs_actual_p2")),
                    papers("debts", Need.NEVER, List.of("assets.470"), Kind.of("debt_statement")),
                    papers(
                            "life_insurance",
                            Need.IF_USED,
                            List.of("assets.406"),
                            Kind.of("life_insurance_value")));

    private Attachments2026() {}

    private static AttachmentRule papers(
            String shortId, Need need, List<String> lines, Kind... papers) {
        return new AttachmentRule(shortId, List.of(papers), lines, need, List.of());
    }

    /** The papers of a list are those that can give a row. */
    private static AttachmentRule list(String shortId, List<String> lines, PaperRows... rows) {
        List<PaperRows> all = List.of(rows);
        return new AttachmentRule(
                shortId,
                all.stream().map(source -> Kind.of(source.type())).toList(),
                lines,
                Need.IF_USED,
                List.copyOf(all));
    }

    private static AttachmentRule ownCosts(Map<String, String> entryByLine) {
        List<String> lines = entryByLine.keySet().stream().sorted().toList();
        return new AttachmentRule(
                "job_costs_list",
                List.of(),
                lines,
                Need.IF_USED,
                lines.stream()
                        .<RowSource>map(line -> new OwnCostRow(line, entryByLine.get(line)))
                        .toList());
    }
}
