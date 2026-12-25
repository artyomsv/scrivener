package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Rule C17, the lines 611 and 612: the limit without children. It is higher if nobody in the return
 * paid into the 2nd pillar or pillar 3a, and no employer did.
 *
 * @param couple this is the line for two persons
 */
record PremiumLimit(String lineId, boolean couple, Limits limits) implements Formula {

    /** The contributions to pillar 3a of both persons, also the purchases. */
    private static final List<String> PILLAR_3A =
            Stream.of(262, 263, 276, 278).map(code -> PensionFormulas.LINE + code).toList();

    /**
     * The deductions for pillar 3a that the user typed. No compared lines: without an earned income
     * these lines have no amount, and that says nothing about the premiums.
     */
    private static final List<String> CLAIMED = List.of("line_260", "line_261", "line_264");

    /** Each of these papers is there only because of a payment. */
    private static final Map<String, List<String>> PAYMENTS =
            Map.of(
                    "pension_fund_purchase", List.of("amount"),
                    "pillar3a_certificate", List.of("paid_ordinary", "paid_purchase"));

    record Limits(RuleConstant withPension, RuleConstant withoutPension) {}

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        if (couple != isCouple(facts)) {
            return new Result(List.of(), Optional.empty());
        }
        ReturnFacts data = new ReturnFacts(facts, entries);
        List<Optional<String>> funds =
                (couple ? Stream.of(Who.ONE, Who.TWO) : Stream.of(Who.ONE))
                        .map(who -> data.answers().text(who.own("pension_fund")))
                        .toList();
        boolean paid =
                funds.contains(Optional.of("YES"))
                        || PILLAR_3A.stream()
                                .flatMap(line -> Stream.ofNullable(otherLines.get(line)))
                                .anyMatch(amount -> amount.amount().signum() > 0)
                        || CLAIMED.stream()
                                .flatMap(entry -> data.answers().amount(entry).stream())
                                .anyMatch(amount -> amount.amount().signum() > 0);
        if (paid) {
            return limit(limits.withPension());
        }
        if (funds.contains(Optional.<String>empty())) {
            return new Result(List.of(), Optional.of(GuideNotes.ANSWER_MISSING));
        }
        if (isContributionPossible(data) || isOwnAmountUnclear(data, otherLines)) {
            return new Result(List.of(), Optional.of(PremiumTexts.FUND_CONTRADICTS));
        }
        return limit(limits.withoutPension());
    }

    static boolean isCouple(YearFacts facts) {
        return Household.adults(facts).size() > 1;
    }

    private static Result limit(RuleConstant constant) {
        Steps steps = new Steps();
        steps.add("premium_base", List.of(Steps.constant(constant)), constant.value());
        return new Result(steps.all(), Optional.empty());
    }

    /** The answers say no. A paper with another answer, or an unread one, decides nothing. */
    private static boolean isContributionPossible(ReturnFacts data) {
        Stream<ValueFact> salary =
                Stream.of("pension_fund_ordinary", "pension_fund_purchase")
                        .flatMap(field ->
                                data.values(Who.ANY, "salary_certificate", field).stream());
        return salary.anyMatch(PremiumLimit::isPaidOrUnread)
                || PAYMENTS.entrySet().stream()
                        .anyMatch(type ->
                                data.papers(type.getKey()).stream()
                                        .anyMatch(
                                                paper -> isPayment(data, paper, type.getValue())));
    }

    /** Also without an amount: the paper itself says that somebody paid. */
    private static boolean isPayment(ReturnFacts data, DocumentFact paper, List<String> fields) {
        List<ValueFact> amounts =
                fields.stream()
                        .flatMap(field -> data.values(Who.ANY, paper, field).stream())
                        .toList();
        return amounts.isEmpty() || amounts.stream().anyMatch(PremiumLimit::isPaidOrUnread);
    }

    private static boolean isPaidOrUnread(ValueFact value) {
        return value.state() != ValueState.CHECKED || ReturnFacts.isMoreThanZero(value);
    }

    /** An own amount that is not 0, or that nobody can read. */
    private static boolean isOwnAmountUnclear(ReturnFacts data, Map<String, Money> otherLines) {
        boolean typed =
                Stream.concat(CLAIMED.stream(), Stream.of("line_280"))
                        .filter(data.answers()::isGiven)
                        .anyMatch(entry ->
                                data.answers()
                                        .amount(entry)
                                        .filter(own -> own.amount().signum() == 0)
                                        .isEmpty());
        return typed
                || PILLAR_3A.stream()
                        .flatMap(line -> Stream.ofNullable(otherLines.get(line)))
                        .anyMatch(amount -> amount.amount().signum() != 0);
    }
}
