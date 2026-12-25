package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.YearFacts;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Line 604. Only a tax statement can name the interest of savings. Another income of a bank paper
 * can hold such an interest too, and the pack does not guess it (docs/spec/07, 13.4).
 */
record SavingsInterest(String lineId) implements Formula {

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        List<DocumentFact> papers = new ArrayList<>();
        List<ValueFact> interest = new ArrayList<>();
        for (DocumentFact paper : facts.documents()) {
            List<ValueFact> known = Paper.values(paper, "savings_interest");
            if (!isOfABank(paper) || (known.isEmpty() && isWithoutIncome(paper))) {
                continue;
            }
            if (!PaperPart.whole(paper).isOfTheReturn(facts)) {
                return new Result(List.of(), Optional.of(AssetTexts.OTHER_OWNER));
            }
            if (known.size() > 9) {
                return new Result(List.of(), Optional.of(PremiumTexts.INTEREST));
            }
            papers.add(paper);
            interest.addAll(known);
        }
        return PremiumPapers.sum(interest, SamePaper.isAmong(papers, "client_last4"));
    }

    private static boolean isOfABank(DocumentFact paper) {
        return isStatement(paper) || PaperPart.isOf(paper, "bank_interest_statement");
    }

    private static boolean isStatement(DocumentFact paper) {
        return PaperPart.isOf(paper, "bank_tax_statement");
    }

    /** Only if somebody checked each 0: a missing or unread amount can be an interest. */
    private static boolean isWithoutIncome(DocumentFact paper) {
        Stream<String> fields =
                isStatement(paper)
                        ? Stream.of("income_a", "income_b")
                        : Stream.of("interest_gross");
        return fields.map(field -> Paper.values(paper, field))
                .allMatch(values ->
                        !values.isEmpty()
                                && values.stream().allMatch(SavingsInterest::isCheckedZero));
    }

    private static boolean isCheckedZero(ValueFact value) {
        return value.state() == ValueState.CHECKED && !ReturnFacts.isMoreThanZero(value);
    }
}
