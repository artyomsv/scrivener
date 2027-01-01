package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Finds two papers that can show the same money, for example a certificate of the year and a bill
 * of one month. The pack cannot decide it, so a person must look. The guide and the overview share
 * this one rule (docs/spec/07, section 11, "Two papers, one amount").
 */
final class SamePaper {

    /**
     * What a thing has of its own. Not a date, a kind or the year of a gap: they can be different
     * on two papers about one amount.
     */
    private static final List<String> NUMBERS =
            List.of(
                    "client_last4",
                    "account_last4",
                    "start_year",
                    "end_year",
                    "contract_last4",
                    "invoice_number");

    /** Only an equal one says something: a corrected statement has an ID of its own. */
    private static final String STATEMENT = "statement_id";

    /** The first and the last day that an amount is for. */
    private static final Map<String, String> PERIODS =
            Map.of("period_from", "period_to", "valid_from", "valid_to");

    private SamePaper() {}

    /**
     * One of two papers.
     *
     * @param proven the checked texts of a field. None if they do not name each thing on the paper
     */
    // holds content
    record Side(DocumentFact paper, Function<String, List<String>> proven) {

        private List<String> texts(String field) {
            return proven.apply(field);
        }

        @Override
        public String toString() {
            return "Side[]";
        }
    }

    /** An equal number comes first: then nothing else proves that they are two things. */
    static boolean canBeOne(Side one, Side other, boolean areOfTwoPersons) {
        return haveOneIssuer(one.paper(), other.paper())
                && (haveOneNumber(one.paper(), other.paper())
                        || (!areOfTwoPersons && !areTwoThings(one, other)));
    }

    /** Two equal readings are a hint that it is one thing, also if nobody checked them. */
    static boolean isOneByNumber(DocumentFact one, DocumentFact other) {
        return haveOneIssuer(one, other) && haveOneNumber(one, other);
    }

    private static boolean haveOneIssuer(DocumentFact one, DocumentFact other) {
        return IssuerName.canBeOne(one.issuer().orElse(""), other.issuer().orElse(""));
    }

    private static boolean haveOneNumber(DocumentFact one, DocumentFact other) {
        return Stream.concat(NUMBERS.stream(), Stream.of(STATEMENT))
                .anyMatch(
                        field -> read(one, field).stream().anyMatch(read(other, field)::contains));
    }

    /** Two numbers that nobody could read are not the same one. */
    private static List<String> read(DocumentFact paper, String field) {
        return Paper.values(paper, field).stream()
                .map(SamePaper::text)
                .filter(text -> !text.isEmpty())
                .toList();
    }

    /** Only what a person checked on both papers is a proof. */
    private static boolean areTwoThings(Side one, Side other) {
        return NUMBERS.stream().anyMatch(field -> !meet(one.texts(field), other.texts(field)))
                || isBefore(one, other)
                || isBefore(other, one);
    }

    /** Two jobs in one year. A certificate of the year and one of a month have a common day. */
    private static boolean isBefore(Side first, Side second) {
        return PERIODS.entrySet().stream()
                .anyMatch(period -> {
                    List<String> ends = first.texts(period.getValue());
                    List<String> starts = second.texts(period.getKey());
                    return !ends.isEmpty()
                            && !starts.isEmpty()
                            && Collections.max(ends).compareTo(Collections.min(starts)) < 0;
                });
    }

    /** The papers of one line. */
    static boolean isAmong(List<DocumentFact> papers) {
        return papers.stream()
                .anyMatch(one ->
                        papers.stream()
                                .filter(other -> !other.documentId().equals(one.documentId()))
                                .filter(other ->
                                        other.documentTypeId().equals(one.documentTypeId()))
                                .anyMatch(other -> isPossible(one, other)));
    }

    /**
     * A paper that is not among those of the line, but has the number of one of them: a word or a
     * name sent it to another line, and the same money would be in both.
     *
     * @param fields the paper needs one of these amounts. Without a field, each paper counts
     */
    static boolean isAtAnotherLine(YearFacts facts, List<DocumentFact> papers, String... fields) {
        Set<UUID> here = Set.copyOf(papers.stream().map(DocumentFact::documentId).toList());
        return facts.documents().stream()
                .filter(other -> !here.contains(other.documentId()))
                .filter(other ->
                        fields.length == 0
                                || Stream.of(fields).anyMatch(field -> hasMoney(other, field)))
                .anyMatch(other ->
                        papers.stream()
                                .filter(one -> one.documentTypeId().equals(other.documentTypeId()))
                                .anyMatch(one -> isOneByNumber(one, other)));
    }

    private static boolean hasMoney(DocumentFact paper, String field) {
        return Paper.values(paper, field).stream().anyMatch(ReturnFacts::isMoreThanZero);
    }

    /**
     * One paper with two amounts of one field, for example a part and the total (docs/spec/07,
     * section 11, "One paper, two amounts"). It always looks at all amounts of the paper: a line
     * that holds only those of one person must find the total at the other one too.
     */
    static boolean isTwiceOn(DocumentFact paper, String field) {
        return !haveOwnNames(Paper.values(paper, field));
    }

    /** An allowance is for a child: the name of the parent who gets it does not say for which. */
    static boolean isTwiceOn(YearFacts facts, DocumentFact paper, String field) {
        return isTwiceOn(facts, paper, Paper.values(paper, field));
    }

    /** The same for each field with an amount: one of them is enough to doubt the whole paper. */
    static boolean isTwiceOn(YearFacts facts, DocumentFact paper) {
        return paper.values().stream()
                .filter(value -> value.type() == ValueType.MONEY)
                .collect(Collectors.groupingBy(ValueFact::fieldId))
                .values()
                .stream()
                .anyMatch(amounts -> isTwiceOn(facts, paper, amounts));
    }

    private static boolean isTwiceOn(YearFacts facts, DocumentFact paper, List<ValueFact> amounts) {
        boolean isWithoutChild =
                amounts.size() > 1
                        && PaperPart.isOf(paper, "family_allowance")
                        && !amounts.stream()
                                .allMatch(value -> PaperValues.isOfAChild(value, facts));
        return isWithoutChild || !haveOwnNames(amounts);
    }

    /**
     * The person of the paper does not count: an amount without an own name can be the total of all
     * persons on it.
     */
    private static boolean haveOwnNames(List<ValueFact> amounts) {
        long names =
                amounts.stream().flatMap(value -> value.personId().stream()).distinct().count();
        if (amounts.size() > 1) {
            String field = amounts.getFirst().fieldId();
            long all = amounts.stream().map(ValueFact::personId).distinct().count();
            if (field.equals("ch-zh-tax.amount")) {
                return all == amounts.size();
            }
            if (field.equals("ch-zh-tax.net_salary")) {
                return all > 1;
            }
            if (field.equals("ch-zh-tax.paid_ordinary")) {
                return names == amounts.size() || !StepCheck.areChecked(amounts);
            }
        }
        return amounts.size() < 2 || names == amounts.size();
    }

    /**
     * One entry of a list with two amounts of one field, or an amount without a row beside rows: it
     * can be the total. Only an own checked number for each of them says that they are two things.
     */
    static boolean isTwiceIn(PaperPart part, List<ValueFact> amounts) {
        return amounts.stream()
                .map(ValueFact::fieldId)
                .distinct()
                .map(field ->
                        amounts.stream().filter(value -> value.fieldId().equals(field)).toList())
                .filter(same -> same.stream().anyMatch(ReturnFacts::isMoreThanZero))
                .filter(same -> !haveOwnNames(same) || isBesideRows(part, same))
                .anyMatch(same -> !hasNumbers(part, same.size()));
    }

    private static boolean isBesideRows(PaperPart part, List<ValueFact> same) {
        return part.row().isEmpty()
                && part.document().values().stream()
                        .filter(value -> value.fieldId().equals(same.getFirst().fieldId()))
                        .anyMatch(value -> value.row().isPresent());
    }

    private static boolean hasNumbers(PaperPart part, int things) {
        return OverviewEntries.NUMBERS.stream()
                .map(field ->
                        Paper.values(part.document(), field).stream()
                                .filter(value -> value.row().equals(part.row()))
                                .toList())
                .filter(StepCheck::areChecked)
                .anyMatch(
                        found -> found.stream().map(SamePaper::text).distinct().count() >= things);
    }

    /** What a paper does not say can be the same as on the other one. */
    static boolean isPossible(DocumentFact one, DocumentFact other) {
        return canBeOne(side(one), side(other), !meet(owners(one), owners(other)));
    }

    private static Side side(DocumentFact paper) {
        return new Side(paper, field -> ofEachThing(paper, field));
    }

    /** A thing on a list without its number can be the one on the other paper. */
    private static List<String> ofEachThing(DocumentFact paper, String field) {
        boolean isProof =
                !OverviewEntries.NUMBERS.contains(field)
                        || rows(paper).allMatch(row -> isOnEachThing(row, field));
        return isProof ? texts(paper, field) : List.of();
    }

    /** The values of each row with an amount. All values without a row are one. */
    private static Stream<List<ValueFact>> rows(DocumentFact paper) {
        List<ValueFact> all = paper.values();
        return all.stream()
                .filter(value -> value.type() == ValueType.MONEY)
                .map(ValueFact::row)
                .distinct()
                .map(row -> all.stream().filter(one -> one.row().equals(row)).toList());
    }

    /**
     * A reading gives no row today. So a field that is there twice says that there are two things,
     * and a number that is there once does not say whose it is.
     */
    private static boolean isOnEachThing(List<ValueFact> row, String field) {
        long numbers = row.stream().filter(value -> Paper.isField(value, field)).count();
        return row.stream().allMatch(value -> count(row, value.fieldId()) <= numbers);
    }

    private static long count(List<ValueFact> row, String fieldId) {
        return row.stream().filter(value -> value.fieldId().equals(fieldId)).count();
    }

    /** An empty side says nothing, so it can be each of the other one. */
    private static boolean meet(Collection<?> one, Collection<?> other) {
        return one.isEmpty() || other.isEmpty() || one.stream().anyMatch(other::contains);
    }

    /** None if one amount names nobody: then it can be of each person. */
    private static List<UUID> owners(DocumentFact paper) {
        List<Optional<UUID>> owners =
                paper.values().stream()
                        .filter(value -> value.type() == ValueType.MONEY)
                        .map(value -> value.personId().or(paper::personId))
                        .toList();
        return owners.contains(Optional.<UUID>empty())
                ? List.of()
                : owners.stream().flatMap(Optional::stream).toList();
    }

    /** None if nobody checked it: a wrong reading must not hide a double paper. */
    static List<String> texts(DocumentFact paper, String field) {
        List<ValueFact> found = Paper.values(paper, field);
        if (!StepCheck.areChecked(found)) {
            return List.of();
        }
        return found.stream().map(SamePaper::text).toList();
    }

    private static String text(ValueFact value) {
        return value.text().replaceAll("\\s", "");
    }
}
