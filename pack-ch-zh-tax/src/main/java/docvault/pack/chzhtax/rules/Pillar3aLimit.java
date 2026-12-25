package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.Step;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * The most that one person can deduct as ordinary contributions to pillar 3a (docs/spec/07, rule
 * C14). It is the small limit with a pension fund. Without one it is a part of the earned income,
 * up to the large limit.
 *
 * @param steps how the part of the earned income came out
 * @param operands the limits. The smallest one counts
 * @param doubt the key of a note
 */
// holds content
record Pillar3aLimit(List<Step> steps, List<Operand> operands, Optional<String> doubt) {

    private static final String INCOME = "ch-zh-tax.line.income.";
    private static final String PURCHASE = "pension_fund_purchase";

    /** Salaries and self-employment, by the codes of person 1. */
    private static final int[] EARNED = {100, 102, 120, 122};

    /** Daily allowances. Whether they count for the part of the income is not clear. */
    private static final int[] REPLACED = {140, 142};

    /**
     * The limit of one person for this year.
     *
     * @param paid the ordinary contributions of the year
     * @return without operands if the limit is not known
     */
    static Pillar3aLimit of(
            Who who,
            BigDecimal paid,
            ReturnFacts data,
            Map<String, Money> lines,
            PensionConstants constants) {
        Optional<String> fund = data.answers().text(who.own("pension_fund"));
        if (fund.isEmpty()) {
            return unknown(GuideNotes.ANSWER_MISSING);
        }
        Steps steps = new Steps();
        List<Operand> income = amounts(who, lines, EARNED);
        BigDecimal earned = income.isEmpty() ? BigDecimal.ZERO : steps.sum(income);
        if (earned.signum() <= 0) {
            return unknown(PensionTexts.INCOME_UNCLEAR);
        }
        if (fund.get().equals("YES")) {
            return new Pillar3aLimit(
                    List.of(), List.of(Steps.constant(constants.small())), Optional.empty());
        }
        BigDecimal share = steps.percent(earned, constants.rate());
        Optional<String> doubt = Optional.empty();
        if (hasFund(who, data)) {
            doubt = Optional.of(PensionTexts.FUND_CONTRADICTS);
        } else if (share.compareTo(constants.large().value()) < 0
                && paid.compareTo(share) >= 0
                && hasOtherIncome(who, data, lines)) {
            doubt = Optional.of(PensionTexts.INCOME_UNCLEAR);
        }
        return new Pillar3aLimit(
                steps.all(),
                List.of(Steps.amount(share), Steps.constant(constants.large())),
                doubt);
    }

    boolean isKnown() {
        return !operands.isEmpty();
    }

    boolean isReachedBy(BigDecimal paid) {
        return operands.stream()
                .map(limit -> limit.money().orElseThrow().amount())
                .anyMatch(limit -> paid.compareTo(limit) >= 0);
    }

    @Override
    public String toString() {
        return "Pillar3aLimit[steps " + steps.size() + "]";
    }

    private static Pillar3aLimit unknown(String note) {
        return new Pillar3aLimit(List.of(), List.of(), Optional.of(note));
    }

    /** A salary certificate, a purchase, or an own amount for the purchases. */
    private static boolean hasFund(Who who, ReturnFacts data) {
        boolean salary =
                Stream.of("pension_fund_ordinary", PURCHASE)
                        .filter(field -> !(field.equals(PURCHASE) && Fault.is("fund_salary")))
                        .flatMap(field -> data.values(who, "salary_certificate", field).stream())
                        .anyMatch(Pillar3aLimit::isPaidOrUnread);
        boolean bought =
                data.papers(who, PURCHASE).stream()
                                .anyMatch(paper ->
                                        !Fault.is("fund_empty")
                                                && Paper.values(paper, "amount").isEmpty())
                        || data.values(who, PURCHASE, "amount").stream()
                                .filter(value -> !Fault.is("fund_paper"))
                                .anyMatch(Pillar3aLimit::isPaidOrUnread);
        return salary || bought || hasOwnPurchase(data);
    }

    private static boolean isPaidOrUnread(ValueFact value) {
        return value.state() != ValueState.CHECKED || ReturnFacts.isMoreThanZero(value);
    }

    /** Line 280 is for both persons. It says nothing if one of them has a pension fund. */
    private static boolean hasOwnPurchase(ReturnFacts data) {
        boolean known =
                Stream.of(Who.ONE, Who.TWO)
                        .anyMatch(who -> data.answers().says(who.own("pension_fund"), "YES"));
        return (!known || Fault.is("fund_of_the_other"))
                && !Fault.is("fund_own")
                && data.answers()
                        .amount("line_280")
                        .filter(own -> own.amount().signum() != 0)
                        .isPresent();
    }

    private static boolean hasOtherIncome(Who who, ReturnFacts data, Map<String, Money> lines) {
        return data.answers().isGiven(who.own("earned_income_other"))
                || !amounts(who, lines, REPLACED).isEmpty();
    }

    private static List<Operand> amounts(Who who, Map<String, Money> lines, int... codes) {
        return IntStream.of(codes)
                .mapToObj(code -> INCOME + who.code(code, 1))
                .filter(lines::containsKey)
                .map(id -> Steps.reference(id, lines.get(id)))
                .toList();
    }
}
