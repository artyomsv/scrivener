package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.Formula.Result;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** The entries of the forms 340 and 355 and of line 30.3, in the order of the papers. */
final class ListEntries {

    /** One of them is enough to tell two papers of one bank or insurer apart. */
    private static final String[] NUMBERS = {
        "client_last4", "account_last4", "start_year", "end_year"
    };

    private final YearFacts facts;

    private ListEntries(YearFacts facts) {
        this.facts = facts;
    }

    static List<ListEntry> of(YearFacts facts) {
        ListEntries entries = new ListEntries(facts);
        return facts.documents().stream()
                .flatMap(entries::ofDocument)
                .filter(entry -> !entry.isEmpty())
                .toList();
    }

    static List<PaperPart> accounts(DocumentFact document) {
        return PaperPart.rows(document, "tax_value", "interest_gross", "withholding_tax");
    }

    private Stream<ListEntry> ofDocument(DocumentFact document) {
        if (PaperPart.isOf(document, "bank_tax_statement")) {
            return statement(PaperPart.whole(document));
        }
        if (PaperPart.isOf(document, "bank_interest_statement")) {
            return accounts(document).stream().flatMap(this::account);
        }
        if (PaperPart.isOf(document, "debt_statement")) {
            return PaperPart.rows(document, "debt", "interest").stream()
                    .flatMap(part ->
                            Stream.of(
                                    sum(ListColumn.DEBT, part, "debt"),
                                    sum(ListColumn.DEBT_INTEREST, part, "interest")));
        }
        if (PaperPart.isOf(document, "life_insurance_value")) {
            return PaperPart.rows(document, "tax_value").stream()
                    .map(part -> sum(ListColumn.INSURANCE, part, "tax_value"));
        }
        return Stream.empty();
    }

    /** A statement without any word about debts has none. */
    private Stream<ListEntry> statement(PaperPart part) {
        Stream<ListEntry> assets =
                Stream.of(
                        total(ListColumn.TAX_VALUE, part, "tax_value_total"),
                        total(ListColumn.INCOME_A, part, "income_a"),
                        total(ListColumn.INCOME_B, part, "income_b"));
        boolean hasDebts =
                !part.values("debt_total").isEmpty() || !part.values("debt_interest").isEmpty();
        return hasDebts
                ? Stream.concat(
                        assets,
                        Stream.of(
                                total(ListColumn.DEBT, part, "debt_total"),
                                total(ListColumn.DEBT_INTEREST, part, "debt_interest")))
                : assets;
    }

    /** The tax that the paper shows sends the interest to column A or B (docs/spec/07, 6.3). */
    private Stream<ListEntry> account(PaperPart part) {
        List<ValueFact> interest = part.values("interest_gross");
        List<ValueFact> tax = part.values("withholding_tax");
        Optional<String> doubt = taxDoubt(interest, tax);
        Result found =
                doubt.map(AmountSteps::unclear).orElseGet(() -> AmountSteps.roundedSum(interest));
        boolean isTaxed = doubt.isEmpty() && AmountSteps.sum(tax).signum() > 0;
        Result other = doubt.isPresent() ? found : AmountSteps.nothing();
        List<ValueFact> values = Stream.concat(interest.stream(), tax.stream()).toList();
        return Stream.of(
                sum(ListColumn.TAX_VALUE, part, "tax_value"),
                entry(ListColumn.INCOME_A, part, values, isTaxed ? found : other),
                entry(ListColumn.INCOME_B, part, values, isTaxed ? other : found));
    }

    /** Several amounts without a row: only if all or none have the tax, the column is clear. */
    private static Optional<String> taxDoubt(List<ValueFact> interest, List<ValueFact> tax) {
        return AmountSteps.doubt(interest)
                .or(() -> AmountSteps.doubt(tax))
                .or(() -> {
                    long taxed =
                            tax.stream()
                                    .filter(value -> AmountSteps.sum(List.of(value)).signum() > 0)
                                    .count();
                    boolean isClear =
                            tax.size() == interest.size() && (taxed == 0 || taxed == tax.size());
                    return isClear ? Optional.empty() : Optional.of(AssetTexts.TAX_UNCLEAR);
                });
    }

    /** A total is on the paper once. The second one could be the same money again. */
    private ListEntry total(ListColumn column, PaperPart part, String field) {
        List<ValueFact> values = part.values(field);
        return values.size() > 1
                ? entry(column, part, values, AmountSteps.unclear(AssetTexts.TOTAL_TWICE))
                : sum(column, part, field);
    }

    private ListEntry sum(ListColumn column, PaperPart part, String field) {
        List<ValueFact> values = part.values(field);
        Result result =
                AmountSteps.doubt(values)
                        .map(AmountSteps::unclear)
                        .orElseGet(() -> AmountSteps.roundedSum(values));
        return entry(column, part, values, result);
    }

    private ListEntry entry(
            ListColumn column, PaperPart part, List<ValueFact> values, Result result) {
        boolean twice =
                result.doubt().isEmpty()
                        && isMoreThanZero(result)
                        && isOnAnotherPaper(column, part.document());
        Result found =
                twice
                        ? new Result(result.steps(), Optional.of(GuideNotes.PAPER_TWICE))
                        : withKind(BankPaper.of(part.document()), result);
        List<ValueFact> used =
                Stream.concat(values.stream(), part.values(BankPaper.FIELD).stream()).toList();
        return ListEntry.of(column, part, facts, used, found);
    }

    /** Without the kind of the statement, the user could type what the import brings too. */
    private static Result withKind(BankPaper kind, Result result) {
        return kind == BankPaper.UNCLEAR && result.doubt().isEmpty()
                ? new Result(result.steps(), Optional.of(BankTexts.UNCLEAR))
                : result;
    }

    private static boolean isMoreThanZero(Result result) {
        return !result.steps().isEmpty() && result.steps().getLast().result().amount().signum() > 0;
    }

    /** For example the tax statement of a bank holds the account of its interest statement too. */
    private boolean isOnAnotherPaper(ListColumn column, DocumentFact paper) {
        return facts.documents().stream()
                .filter(other -> !other.documentId().equals(paper.documentId()))
                .filter(other -> hasColumn(other, column))
                .anyMatch(other -> SamePaper.isPossible(paper, other, NUMBERS));
    }

    private static boolean hasDebt(DocumentFact paper, String total) {
        return PaperPart.isOf(paper, "debt_statement")
                || (PaperPart.isOf(paper, "bank_tax_statement")
                        && Paper.values(paper, total).stream()
                                .anyMatch(ReturnFacts::isMoreThanZero));
    }

    private static boolean hasColumn(DocumentFact paper, ListColumn column) {
        boolean statement = PaperPart.isOf(paper, "bank_tax_statement");
        return switch (column) {
            case TAX_VALUE, INCOME_A, INCOME_B ->
                    statement || PaperPart.isOf(paper, "bank_interest_statement");
            case DEBT -> hasDebt(paper, "debt_total");
            case DEBT_INTEREST -> !Fault.is("twice") && hasDebt(paper, "debt_interest");
            case INSURANCE -> PaperPart.isOf(paper, "life_insurance_value");
        };
    }
}
