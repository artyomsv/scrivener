package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.Step;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/** Rule C05: the claim is a share of column A, and the papers must say the same. */
record WithholdingClaim(RuleConstant rate) implements Formula {

    /** The differences that docs/spec/07, 7.3 permits for one paper or one account. */
    private static final BigDecimal STATEMENT_DIFFERENCE = new BigDecimal("1.00");

    private static final BigDecimal ACCOUNT_DIFFERENCE = new BigDecimal("0.05");

    /** Each entry of column A is rounded, so it can differ from its paper by half a franc. */
    private static final BigDecimal ROUNDING = new BigDecimal("0.50");

    /** The gross income of one paper with its claim, and how much they can differ. */
    private record Claim(List<ValueFact> income, List<ValueFact> tax, BigDecimal difference) {

        boolean isReadable() {
            return AmountSteps.doubt(income).isEmpty();
        }

        boolean isWithoutAClaim() {
            return tax.isEmpty() && AmountSteps.sum(income).signum() == 0;
        }
    }

    @Override
    public String lineId() {
        return "ch-zh-tax.line.securities.540";
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        String columnA = ListColumn.INCOME_A.totalId();
        Money income = otherLines.get(columnA);
        if (income == null) {
            return AmountSteps.nothing();
        }
        Optional<String> unusable = AmountSteps.doubt(Optional.of(income));
        if (unusable.isPresent()) {
            return AmountSteps.unclear(unusable.get());
        }
        Step share =
                AmountSteps.step(
                        "share_of_income_a",
                        List.of(AmountSteps.reference(columnA, income), AmountSteps.rate(rate)),
                        share(income.amount()));
        Step claim = AmountSteps.toFiveRappen(AmountSteps.result(share));
        return new Result(List.of(share, claim), doubt(facts, claim.result().amount()));
    }

    private BigDecimal share(BigDecimal income) {
        return income.multiply(rate.value()).movePointLeft(2);
    }

    private Optional<String> doubt(YearFacts facts, BigDecimal calculated) {
        List<Claim> claims =
                facts.documents().stream()
                        .flatMap(WithholdingClaim::claims)
                        .filter(Claim::isReadable)
                        .filter(claim -> !claim.isWithoutAClaim())
                        .toList();
        return claims.stream()
                .map(this::doubt)
                .flatMap(Optional::stream)
                .findFirst()
                .or(() -> compared(claims, calculated));
    }

    private static Stream<Claim> claims(DocumentFact document) {
        if (PaperPart.isOf(document, "bank_tax_statement")) {
            PaperPart part = PaperPart.whole(document);
            return Stream.of(
                    new Claim(
                            part.values("income_a"),
                            part.values("withholding_claim"),
                            STATEMENT_DIFFERENCE));
        }
        if (PaperPart.isOf(document, "bank_interest_statement")) {
            return ListEntries.accounts(document).stream()
                    .map(part ->
                            claim(part.values("interest_gross"), part.values("withholding_tax")))
                    .filter(claim -> !isUntaxed(claim.tax()));
        }
        return Stream.empty();
    }

    private static Claim claim(List<ValueFact> interest, List<ValueFact> tax) {
        BigDecimal accounts = BigDecimal.valueOf(interest.size());
        return new Claim(interest, tax, ACCOUNT_DIFFERENCE.multiply(accounts));
    }

    /** Then the interest is in column B. */
    private static boolean isUntaxed(List<ValueFact> tax) {
        return AmountSteps.doubt(tax).isEmpty() && AmountSteps.sum(tax).signum() == 0;
    }

    private Optional<String> doubt(Claim claim) {
        if (claim.tax().size() > claim.income().size()) {
            return Optional.of(AssetTexts.TOTAL_TWICE);
        }
        return AmountSteps.doubt(claim.tax())
                .or(() ->
                        differs(
                                share(AmountSteps.sum(claim.income())),
                                AmountSteps.sum(claim.tax()),
                                claim.difference()));
    }

    /** An own amount for column A can contradict the papers too. */
    private Optional<String> compared(List<Claim> claims, BigDecimal calculated) {
        if (claims.isEmpty()) {
            return Optional.empty();
        }
        BigDecimal onPapers =
                claims.stream()
                        .map(claim -> AmountSteps.sum(claim.tax()))
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal permitted =
                claims.stream()
                        .map(claim -> claim.difference().add(share(ROUNDING)))
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        return differs(calculated, onPapers, permitted);
    }

    private static Optional<String> differs(BigDecimal one, BigDecimal two, BigDecimal permitted) {
        return one.subtract(two).abs().compareTo(permitted) > 0
                ? Optional.of(AssetTexts.CLAIM_DIFFERS)
                : Optional.empty();
    }
}
