package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.LineInputs.line;

import docvault.pack.chzhtax.rules.Paper.Choice;
import java.util.List;
import java.util.stream.Stream;

/** The inputs of the forms 365, 367 and 370. */
final class SubInputs2026 {

    private static final String BILL = "medical_bill";
    private static final String PREMIUMS = "premiums";
    private static final String EDUCATION = "education";
    private static final String HEALTH = "health";

    /** The groups of form 370, in the order of its lines. */
    static final List<String> COST_GROUPS =
            List.of("DOCTOR", "DENTIST", "CARE", "HOSPITAL", "THERAPY", "GLASSES", "OTHER");

    static final Choice ACCIDENT = new Choice("premium_kind", List.of("ACCIDENT"), List.of("LIFE"));
    static final Choice LIFE = ACCIDENT.opposite();

    /** A bill that the insurer already lists would count twice. */
    private static final Choice NOT_LISTED = Choice.no("in_insurer_overview");

    private SubInputs2026() {}

    static List<LineInputs> premiums() {
        String paper = "health_premiums";
        String bill = "insurance_premium";
        return List.of(
                line(PREMIUMS, 601).paper(paper, "premiums_health").always(paper).build(),
                line(PREMIUMS, 602)
                        .paper(paper, "premiums_accident")
                        .paper(bill, "amount", ACCIDENT)
                        .always(bill)
                        .build(),
                line(PREMIUMS, 603).paper(bill, "amount", LIFE).always(bill).build(),
                savingsInterest(),
                line(PREMIUMS, 607).lines(PREMIUMS, 601, 602, 603, 604).build(),
                line(PREMIUMS, 605)
                        .paper(paper, "premium_reduction")
                        .paper(paper, "reduction_included")
                        .build(),
                line(PREMIUMS, 606).lines(PREMIUMS, 607, 605).build(),
                limit(611)
                        .role("PARTNER")
                        .answers("pension_fund_p2")
                        .compared("persons.pension_fund_p2")
                        .build(),
                limit(612).build(),
                limit(613)
                        .role("CHILD")
                        .entries("children_outside_household")
                        .compared("income_total", 370, 372)
                        .build(),
                limit(614).role("OTHER").compared("income_total", 374).build(),
                limit(615).role("OTHER").compared("income_total", 374).build(),
                line(PREMIUMS, 616)
                        .lines(PREMIUMS, 611, 612, 613, 614, 615)
                        .compared("income_total", 370, 372, 374)
                        .build(),
                line(PREMIUMS, 270).lines(PREMIUMS, 606, 616).build());
    }

    private static LineInputs savingsInterest() {
        return line(PREMIUMS, 604)
                .paper("bank_tax_statement", "savings_interest")
                .always("bank_tax_statement", "bank_interest_statement")
                .entries(SavingsInterest.OWN_INCOME.toArray(String[]::new))
                .build();
    }

    /** No premium, no limit. The base limit depends on the pension fund and on pillar 3a. */
    private static LineInputs.Builder limit(int code) {
        LineInputs.Builder line = line(PREMIUMS, code).lines(PREMIUMS, 606);
        if (code <= 612) {
            line.answers("pension_fund_p1")
                    .compared("persons.pension_fund_p1")
                    .compared("deductions", 262, 263, 276, 278);
        }
        return line;
    }

    static List<LineInputs> education() {
        LineInputs total = line(EDUCATION, 292).lines(EDUCATION, 2920, 2921).build();
        return Stream.concat(Who.each(SubInputs2026::education).stream(), Stream.of(total))
                .toList();
    }

    private static List<LineInputs> education(Who who) {
        int paid = who.code(2902, 3);
        return List.of(
                line(EDUCATION, who.code(2900, 3))
                        .person(who)
                        .paper("education_cost", "amount")
                        .build(),
                line(EDUCATION, who.code(2901, 3))
                        .person(who)
                        .paper("education_cost", "paid_by_others")
                        .build(),
                line(EDUCATION, paid)
                        .person(who)
                        .lines(EDUCATION, who.code(2900, 3), who.code(2901, 3))
                        .build(),
                line(EDUCATION, who.code(2920, 1))
                        .person(who)
                        .answers(who.own("education_allowed"))
                        .lines(EDUCATION, paid)
                        .build());
    }

    static List<LineInputs> health() {
        String overview = "health_costs_overview";
        return List.of(
                line(HEALTH, 300).paper(overview, "own_share_total").build(),
                bills(301, "DOCTOR"),
                bills(302, "DENTIST"),
                bills(303, "CARE"),
                bills(304, "HOSPITAL"),
                bills(305, "THERAPY"),
                bills(307, "GLASSES", "OTHER"),
                line(HEALTH, 317)
                        .paper(overview, "not_covered")
                        .lines(HEALTH, 300, 301, 302, 303, 304, 305, 307)
                        .build(),
                line(HEALTH, 308).paper(BILL, "amount_reimbursed", NOT_LISTED).build(),
                line(HEALTH, 318).lines(HEALTH, 308, 311, 312).build(),
                line(HEALTH, 314).lines(HEALTH, 317, 318).build(),
                line(HEALTH, 313).lines(HEALTH, 314, 315).build(),
                line(HEALTH, 319).lines(HEALTH, 313).compared("income_total", 310).build(),
                line(HEALTH, 320).lines(HEALTH, 313, 319).build());
    }

    private static LineInputs bills(int code, String... groups) {
        List<String> words = List.of(groups);
        List<String> others = COST_GROUPS.stream().filter(word -> !words.contains(word)).toList();
        return line(HEALTH, code)
                .paper(BILL, "amount_total", NOT_LISTED, new Choice("cost_group", words, others))
                .build();
    }
}
