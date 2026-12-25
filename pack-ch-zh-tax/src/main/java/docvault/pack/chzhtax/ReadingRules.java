package docvault.pack.chzhtax;

import java.util.List;
import java.util.Map;

/**
 * The extra rules for reading one document type (docs/spec/07, sections 3.1, 6 and 7.3). A name in
 * braces is the short ID of a field or type.
 */
final class ReadingRules {

    private static final String REFERENCE_DATE =
            "The year is the one of the reference date 31 December.";

    private static final String PRINTED_PERIOD = "The year is the one of the printed period.";

    private static final String TAX_PERIOD =
            "The year is the tax period of the paper, not the year of its date.";

    private static final String PAID_DIRECTLY =
            "{paid_directly} is true if the office pays the person, and not through the employer.";

    private static final Map<String, List<String>> ALL =
            Map.ofEntries(
                    entry(
                            "salary_certificate",
                            "Find a value by the printed number or letter of its line, not by its"
                                    + " position.",
                            "The year is the one of field D.",
                            "Return {free_transport} (field F) and {canteen} (field G) only if the"
                                    + " box has a cross. Then `text` is true.",
                            "Return one {fringe_benefits} for each of the lines 2.1, 2.2 and 2.3"
                                    + " that has an amount.",
                            "Return one {expenses_flat} for each of the lines 13.2.1, 13.2.2 and"
                                    + " 13.2.3 that has an amount.",
                            "{side_job} is never on the paper. Put it into `notFound`.",
                            "If field B (Rentenbescheinigung) has a cross, `documentTypeId` is"
                                    + " {unsupported_tax_paper}. Then return no values."),
                    entry(
                            "pillar3a_certificate",
                            "The year is the one of the payment, not the year of the date of the"
                                    + " paper.",
                            "The ordinary payment {paid_ordinary} (field q) and the purchase"
                                    + " {paid_purchase} (field x) are two fields. Never add them.",
                            "Return one {purchase_for_year} (field t) for each line of number 3.",
                            "Do not read number 1 of the form. It is for the pension fund."),
                    entry(
                            "pension_fund_purchase",
                            "The year is the one of the payment, not the year of the date of the"
                                    + " paper.",
                            "{amount} is field j (Freiwillige Einkaufsbeiträge).",
                            "Do not read field k (Ordentliche und obligatorische"
                                    + " Erhöhungsbeiträge) or the numbers 2 and 3 of the form."),
                    entry(
                            "bank_tax_statement",
                            "Read only the totals of the summary page. Ignore single lines.",
                            REFERENCE_DATE,
                            "{income_a} is the income with withholding tax (Verrechnungssteuer),"
                                    + " {income_b} the income without it.",
                            "{e_statement} is true if the paper says eSteuerauszug."),
                    entry(
                            "bank_interest_statement",
                            "Return one set of values for each account, in the printed order.",
                            REFERENCE_DATE),
                    entry("debt_statement", REFERENCE_DATE),
                    entry(
                            "health_premiums",
                            "Return the sum of the year, not of a month. If the paper shows only"
                                    + " months, return each month as its own value.",
                            PRINTED_PERIOD,
                            "{reduction_included} is true if the paper says that the premium"
                                    + " reduction is already taken off."),
                    entry("health_costs_overview", PRINTED_PERIOD),
                    entry(
                            "medical_bill",
                            "Never read the kind of illness or treatment.",
                            "Choose {cost_group} by the kind of the sender, not by the treatment.",
                            "The year is the one of the date of the bill."),
                    entry(
                            "childcare_statement",
                            "If the paper shows an amount for meals, return it as {meals_part} and"
                                    + " the total as {costs_total}.",
                            "{costs_flat} is true if the paper shows only one flat amount without"
                                    + " its parts.",
                            "The year is the one of the care and the payment, as printed."),
                    entry("family_allowance", PAID_DIRECTLY),
                    entry("daily_allowance", PAID_DIRECTLY),
                    entry(
                            "education_cost",
                            "The year is the one in which the cost was due or paid, not the year"
                                    + " of the course."),
                    entry("donation_receipt", "The year is the one of the donation, as printed."),
                    entry(
                            "filed_return",
                            "A field that ends in _state is in the column Staatssteuer, a field"
                                    + " that ends in _federal is in the column Bundessteuer.",
                            TAX_PERIOD),
                    entry(
                            "tax_decision",
                            "State tax (Staatssteuer) and federal tax (direkte Bundessteuer) are"
                                    + " two papers or two parts. Return {tax_kind} for each part.",
                            TAX_PERIOD),
                    entry("tax_bill", TAX_PERIOD),
                    entry(
                            "unsupported_tax_paper",
                            "Return only {topic}. Return no amount and no other fact."));

    private ReadingRules() {}

    /** Empty for a type that needs no more than the common rules. */
    static List<String> of(String typeId) {
        return ALL.getOrDefault(typeId, List.of());
    }

    private static Map.Entry<String, List<String>> entry(String shortId, String... rules) {
        return Map.entry(Names.id(shortId), List.of(rules));
    }
}
