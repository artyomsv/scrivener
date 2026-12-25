package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.LineInputs.line;

import docvault.pack.chzhtax.rules.Paper.Choice;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/** The inputs of each supported line, by the rules C01 to C35 of docs/spec/07, section 11. */
final class Inputs2026 {

    private static final String SALARY = "salary_certificate";
    private static final String BANK = "bank_tax_statement";
    private static final String INTEREST = "bank_interest_statement";

    static final Choice MAIN_JOB = Choice.no("side_job");
    static final Choice SIDE_JOB = Choice.yes("side_job");
    static final Choice PAID_DIRECTLY = Choice.yes("paid_directly");
    static final Choice UNEMPLOYMENT =
            new Choice(
                    "kind",
                    List.of("UNEMPLOYMENT"),
                    List.of("MATERNITY", "ILLNESS", "ACCIDENT", "SERVICE"));
    static final Choice OTHER_ALLOWANCE = UNEMPLOYMENT.opposite();
    static final Choice PARTY = new Choice("receiver_kind", List.of("PARTY"), List.of("CHARITY"));
    static final Choice CHARITY = PARTY.opposite();

    /** What was really paid is only a note on the form. The deduction is in another line. */
    private static final Set<String> PAID = Set.of("262", "263", "276", "278");

    static final List<LineInputs> ALL =
            Stream.of(
                            persons(),
                            income(),
                            Who.each(Inputs2026::jobCosts),
                            SubInputs2026.premiums(),
                            SubInputs2026.education(),
                            securitiesAndDebts(),
                            SubInputs2026.health(),
                            deductions(),
                            incomeTotal(),
                            assets())
                    .flatMap(List::stream)
                    .toList();

    private Inputs2026() {}

    private static List<LineInputs> persons() {
        return List.of(
                pensionFund(Who.ONE),
                pensionFund(Who.TWO),
                line("persons.children").role("CHILD").build(),
                line("persons.supported").role("OTHER").build());
    }

    private static LineInputs pensionFund(Who who) {
        String name = who.own("pension_fund");
        return line("persons." + name)
                .person(who)
                .paper(SALARY, "pension_fund_ordinary")
                .text(name)
                .build();
    }

    private static List<LineInputs> income() {
        List<LineInputs> last =
                List.of(
                        line("income", 150).lines("securities", 150).build(),
                        line("income", 199)
                                .answers("complete_income", "full_year_zurich")
                                .lines(linesBefore("income", "199"))
                                .build());
        return Stream.of(Who.each(Inputs2026::earned), last).flatMap(List::stream).toList();
    }

    private static List<LineInputs> earned(Who who) {
        return List.of(
                line("income", who.code(100, 1))
                        .person(who)
                        .paper(SALARY, "net_salary", MAIN_JOB)
                        .build(),
                line("income", who.code(102, 1))
                        .person(who)
                        .paper(SALARY, "net_salary", SIDE_JOB)
                        .paper(SALARY, "source_tax", SIDE_JOB)
                        .build(),
                line("income", who.code(140, 1))
                        .person(who)
                        .paper("daily_allowance", "amount", UNEMPLOYMENT, PAID_DIRECTLY)
                        .build(),
                line("income", who.code(142, 1))
                        .person(who)
                        .paper("daily_allowance", "amount", OTHER_ALLOWANCE, PAID_DIRECTLY)
                        .paper("family_allowance", "amount", PAID_DIRECTLY)
                        .build());
    }

    private static List<LineInputs> jobCosts(Who who) {
        int base = who.code(200, 20);
        return List.of(
                job(who, 1)
                        .paper("transport_pass", "amount")
                        .asks(who.own("travel_kind"))
                        .entries(who.own("travel_ticket_cost"))
                        .build(),
                job(who, 2).asks(who.own("travel_kind")).build(),
                job(who, 4)
                        .asks(who.own("travel_kind"))
                        .entries(
                                who.own("travel_days"),
                                who.own("travel_km_per_day"),
                                who.own("travel_reason"))
                        .build(),
                job(who, 5)
                        .paper(SALARY, "free_transport", MAIN_JOB)
                        .answers(who.own("travel_kind"))
                        .lines("job_costs", base + 1, base + 2, base + 4)
                        .build(),
                job(who, 6).paper(SALARY, "canteen", MAIN_JOB).asks(who.own("meal_days")).build(),
                job(who, 8).paper(SALARY, "canteen", MAIN_JOB).asks(who.own("meal_days")).build(),
                job(who, 10).asks(who.own("shift_days")).build(),
                job(who, 12).paper(SALARY, "net_salary", MAIN_JOB).build(),
                job(who, 13).entries(who.own("job_costs_actual")).build(),
                job(who, 16).paper(SALARY, "net_salary", SIDE_JOB).build(),
                job(who, 17).entries(who.own("side_job_costs_actual")).build(),
                jobTotal(who));
    }

    private static LineInputs jobTotal(Who who) {
        int base = who.code(200, 20);
        return job(who, 20)
                .lines("job_costs", base + 5, base + 6, base + 8, base + 10, base + 12, base + 13)
                .lines("job_costs", who.code(2860, 1), base + 16, base + 17)
                .build();
    }

    private static LineInputs.Builder job(Who who, int line) {
        return line("job_costs", who.code(200, 20) + line).person(who);
    }

    private static List<LineInputs> securitiesAndDebts() {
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

    private static List<LineInputs> deductions() {
        return List.of(
                line("deductions", 220).lines("job_costs", 220).build(),
                line("deductions", 240).lines("job_costs", 240).build(),
                line("deductions", 250).lines("debts", 3201).compared("income", 150).build(),
                paid3a(Who.ONE),
                paid3a(Who.TWO),
                pillar3a(Who.ONE),
                pillar3a(Who.TWO),
                purchase3a(Who.ONE),
                purchase3a(Who.TWO),
                line("deductions", 264)
                        .lines("deductions", 276, 278)
                        .compared("deductions", 260, 261)
                        .compared("income", 100, 101, 102, 103, 120, 121, 122, 123)
                        .compared("income", 140, 141, 142, 143)
                        .build(),
                line("deductions", 270).lines("premiums", 270).build(),
                line("deductions", 280)
                        .paper("pension_fund_purchase", "amount")
                        .paper(SALARY, "pension_fund_purchase")
                        .build(),
                line("deductions", 292).lines("education", 292).build(),
                line("deductions", 283)
                        .paper(BANK, "securities_value")
                        .paper(BANK, "expense_item")
                        .build(),
                line("deductions", 284).paper("donation_receipt", "amount", PARTY).build(),
                childcare(),
                line("deductions", 290)
                        .role("PARTNER")
                        .entries("earned_income_other_p1", "earned_income_other_p2")
                        .lines("income", 100, 101, 102, 103)
                        .compared("deductions", 220, 240, 260, 261, 264, 280)
                        .build(),
                line("deductions", 299)
                        .answers("complete_deductions", "full_year_zurich")
                        .lines(linesBefore("deductions", "299"))
                        .build());
    }

    private static LineInputs paid3a(Who who) {
        return line("deductions", who.code(262, 1))
                .person(who)
                .paper("pillar3a_certificate", "paid_ordinary")
                .build();
    }

    private static LineInputs pillar3a(Who who) {
        return line("deductions", who.code(260, 1))
                .person(who)
                .answers(who.own("pension_fund"))
                .lines("deductions", who.code(262, 1))
                .compared("persons." + who.own("pension_fund"))
                .compared("income", who.code(100, 1), who.code(102, 1))
                .compared("income", who.code(120, 1), who.code(122, 1))
                .compared("income", who.code(140, 1), who.code(142, 1))
                .build();
    }

    private static LineInputs purchase3a(Who who) {
        return line("deductions", who.code(276, 2))
                .person(who)
                .paper("pillar3a_certificate", "paid_purchase")
                .paper("pillar3a_certificate", "purchase_for_year")
                .build();
    }

    private static LineInputs childcare() {
        String paper = "childcare_statement";
        return line("deductions", 376)
                .answers("shared_custody", "childcare_allowed")
                .paper(paper, "costs_total")
                .paper(paper, "costs_flat")
                .paper(paper, "meals_part")
                .paper(paper, "subsidy")
                .build();
    }

    private static List<LineInputs> incomeTotal() {
        String section = "income_total";
        return List.of(
                line(section, 199).lines("income", 199).build(),
                line(section, 299).lines("deductions", 299).build(),
                line(section, 310).lines(section, 199, 299).build(),
                line(section, 320).lines("health", 320).build(),
                line(section, 324)
                        .paper("donation_receipt", "amount", CHARITY)
                        .compared(section, 310)
                        .build(),
                line(section, 350).lines(section, 310, 320, 324).build(),
                line(section, 370)
                        .role("CHILD")
                        .answers("shared_custody")
                        .entries("adult_children_in_education")
                        .build(),
                line(section, 365).role("PARTNER").build(),
                line(section, 390).lines(section, 350, 370, 372, 374, 365).build());
    }

    private static List<LineInputs> assets() {
        String section = "assets";
        return List.of(
                line(section, 400).lines("securities", 400).build(),
                line(section, 404).entries("cash_and_metals").build(),
                line(section, 406).paper("life_insurance_value", "tax_value").build(),
                line(section, 412).entries("vehicle_value").build(),
                line(section, 416).entries("other_assets").build(),
                line(section, 460)
                        .answers("complete_assets", "full_year_zurich")
                        .lines(linesBefore(section, "460"))
                        .build(),
                line(section, 470).lines("debts", 3200).build(),
                line(section, 490)
                        .answers("complete_assets", "full_year_zurich")
                        .lines(section, 460, 470)
                        .build());
    }

    /** Also the lines without a rule: an open one keeps the total from READY. */
    private static List<FormLine> linesBefore(String shortId, String total) {
        return Form2026.SECTIONS.stream()
                .filter(section -> section.shortId().equals(shortId))
                .flatMap(section -> section.all().stream())
                .takeWhile(line -> !line.code().equals(total))
                .filter(line -> !shortId.equals("deductions") || !PAID.contains(line.code()))
                .toList();
    }
}
