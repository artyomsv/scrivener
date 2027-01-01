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
                && meet(one.texts("purchase_for_year"), other.texts("purchase_for_year"))
                && !isBefore(one, other)
                && !isBefore(other, one)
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
        return Stream.concat(NUMBERS.stream(), Stream.of(STATEMENT).filter(String::isEmpty))
                .anyMatch(
                        field -> read(one, field).stream().anyMatch(read(other, field)::contains));
    }

    /** Two numbers that nobody could read are not the same one. */
    private static List<String> read(DocumentFact paper, String field) {
        return Paper.values(paper, field).stream()
                .filter(value -> StepCheck.areChecked(List.of(value)))
                .map(SamePaper::text)
                .filter(text -> !text.isEmpty())
                .toList();
    }

    /** Only what a person checked on both papers is a proof. */
    private static boolean areTwoThings(Side one, Side other) {
        return NUMBERS.stream()
                        .filter(field -> !field.equals("contract_last4"))
                        .anyMatch(field -> !meet(one.texts(field), other.texts(field)))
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
     * One paper with two amounts of one field for one person, for example a part and the total. An
     * amount that names nobody can be of the same person.
     */
    static boolean isTwiceOn(DocumentFact paper, String field) {
        List<Optional<UUID>> owners =
                Paper.values(paper, field).stream()
                        .map(value -> value.personId().or(paper::personId))
                        .toList();
        Set<Optional<UUID>> different = Set.copyOf(owners);
        return different.size() < owners.size()
                || (different.size() > 1 && different.contains(Optional.<UUID>empty()));
    }

    /** What a paper does not say can be the same as on the other one. */
    static boolean isPossible(DocumentFact one, DocumentFact other) {
        return canBeOne(side(one), side(other), !meet(owners(one), owners(other)));
    }

    private static Side side(DocumentFact paper) {
        return new Side(paper, field -> ofEachRow(paper, field));
    }

    /** A row of a list without its number can be the thing on the other paper. */
    private static List<String> ofEachRow(DocumentFact paper, String field) {
        List<String> texts = texts(paper, field);
        long rows =
                paper.values().stream()
                        .filter(value -> value.type() == ValueType.MONEY)
                        .map(ValueFact::row)
                        .distinct()
                        .count();
        return OverviewEntries.NUMBERS.contains(field) && texts.size() > rows ? List.of() : texts;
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
