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
                            Who.each(JobInputs2026::jobCosts),
                            SubInputs2026.premiums(),
                            SubInputs2026.education(),
                            AssetInputs2026.securitiesAndDebts(),
                            SubInputs2026.health(),
                            deductions(),
                            incomeTotal(),
                            AssetInputs2026.assets())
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

    private static LineInputs assetCosts() {
        return line("deductions", 283)
                .paper(BANK, "securities_value")
                .paper(BANK, "expense_item")
                .asks(AssetCosts.KIND)
                .build();
    }

    private static List<LineInputs> deductions() {
        return List.of(
                line("deductions", 220).lines("job_costs", 220).build(),
                line("deductions", 240).lines("job_costs", 240).build(),
                line("deductions", 250).lines("debts", 3201).compared("income", 150, 188).build(),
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
                assetCosts(),
                line("deductions", 284).paper("donation_receipt", "amount", PARTY).build(),
                childcare(),
                line("deductions", 290)
                        .role("PARTNER")
                        .entries("earned_income_other_p1", "earned_income_other_p2")
                        .lines("income", 100, 101, 102, 103, 120, 121, 122, 123)
                        .lines("income", 140, 141, 142, 143)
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
                .always(paper)
                .build();
    }

    private static List<LineInputs> incomeTotal() {
        String section = "income_total";
        return List.of(
                line(section, 199).lines("income", 199).build(),
                line(section, 299).lines("deductions", 299).build(),
                line(section, 310)
                        .answers("complete_income", "complete_deductions", "full_year_zurich")
                        .lines(section, 199, 299)
                        .build(),
                line(section, 320).lines("health", 320).build(),
                line(section, 324)
                        .paper("donation_receipt", "amount", CHARITY)
                        .compared(section, 310)
                        .build(),
                line(section, 350).lines(section, 310, 320, 324).build(),
                line(section, 370)
                        .role("CHILD")
                        .answers("shared_custody")
                        .entries("adult_children_in_education", ChildUpkeep.ENTRY)
                        .build(),
                line(section, 365).role("PARTNER").build(),
                line(section, 390).lines(section, 350, 370, 372, 374, 365).build());
    }

    /** Also the lines without a rule: an open one keeps the total from READY. */
    static List<FormLine> linesBefore(String shortId, String total) {
        return Form2026.SECTIONS.stream()
                .filter(section -> section.shortId().equals(shortId))
                .flatMap(section -> section.all().stream())
                .takeWhile(line -> !line.code().equals(total))
                .filter(line -> !shortId.equals("deductions") || !PAID.contains(line.code()))
                .toList();
    }
}
