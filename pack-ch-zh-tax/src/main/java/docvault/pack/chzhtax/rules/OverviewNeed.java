package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueType;
import docvault.pack.chzhtax.rules.OverviewRow.Less;
import docvault.pack.chzhtax.rules.OverviewRow.Part;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Finds a paper whose amount nobody read. Without it, a sum would be too low in silence. */
final class OverviewNeed {

    /** It has each total once, for whomever. */
    private static final String STATEMENT = "bank_tax_statement";

    /** One of the two is not enough. */
    private static final Set<String> EACH = Set.of("income_a", "income_b");

    /** A paper without the first amount has none, as long as the second one is not above 0. */
    private static final Map<String, String> ONLY_WITH =
            Map.of(
                    "debt_total", "debt_interest",
                    "debt_interest", "debt_total",
                    "withholding_claim", "income_a");

    private OverviewNeed() {}

    /** In a list, each account, debt or insurance counts for itself. Else each person does. */
    static int missing(Part part, DocumentFact paper) {
        if (OverviewList.isOf(part.type())) {
            OverviewList list = OverviewList.of(part.type(), paper);
            return part.fields().stream().mapToInt(list::missing).sum();
        }
        if (!Set.of("childcare_statement", STATEMENT).contains(part.type())) {
            return isMissing(part, paper) ? 1 : 0;
        }
        return perPerson(part, paper).stream().anyMatch(own -> isMissing(part, own)) ? 1 : 0;
    }

    private static boolean isMissing(Part part, DocumentFact paper) {
        List<String> missing =
                part.fields().stream().filter(field -> isEmpty(paper, field)).toList();
        boolean isNeeded =
                missing.size() == part.fields().size()
                        ? missing.stream().anyMatch(field -> isExpected(paper, field))
                        : missing.stream().anyMatch(field -> isNeeded(part, paper, field));
        return isNeeded || part.less().filter(less -> isLessMissing(less, paper)).isPresent();
    }

    /**
     * Without what comes off, the amount of a person would be too high. And what comes off for one
     * person must not make the amount of another one smaller. A paper with only such an amount is
     * no doubt: the others are on another paper.
     */
    static boolean isOneSideMissing(Part part, Less less, DocumentFact paper) {
        long persons = perPerson(part, paper).stream().filter(own -> hasAmount(part, own)).count();
        return isLessMissing(less, paper)
                || (less.isNeeded() && Paper.values(paper, less.field()).size() < persons);
    }

    private static boolean isLessMissing(Less less, DocumentFact paper) {
        boolean isNamed =
                less.choices().stream().anyMatch(choice -> !choice.values(paper).isEmpty());
        boolean isAsked =
                less.isNeeded()
                        || (isNamed && OverviewShare.match(less.choices(), paper) != Match.NO);
        return isAsked && isEmpty(paper, less.field());
    }

    /** The paper once for each person who has an amount on it, with only the own amounts. */
    private static List<DocumentFact> perPerson(Part part, DocumentFact paper) {
        Set<Optional<UUID>> persons =
                paper.values().stream()
                        .filter(value -> value.type() == ValueType.MONEY)
                        .map(value -> owner(paper, value))
                        .collect(Collectors.toSet());
        return persons.isEmpty() || part.type().equals("other")
                ? List.of(paper)
                : persons.stream().map(person -> only(person, paper)).toList();
    }

    private static DocumentFact only(Optional<UUID> person, DocumentFact paper) {
        return new DocumentFact(
                paper.documentId(),
                paper.documentTypeId(),
                paper.personId(),
                paper.issuer(),
                paper.values().stream()
                        .filter(value ->
                                value.type() != ValueType.MONEY
                                        || owner(paper, value).equals(person))
                        .toList());
    }

    private static Optional<UUID> owner(DocumentFact paper, ValueFact value) {
        return value.personId().or(paper::personId);
    }

    private static boolean hasAmount(Part part, DocumentFact paper) {
        return part.fields().stream().anyMatch(field -> !isEmpty(paper, field));
    }

    private static boolean isNeeded(Part part, DocumentFact paper, String field) {
        return EACH.contains(field) || new Paper(part.type(), field, List.of()).isNeeded(paper);
    }

    private static boolean isExpected(DocumentFact paper, String field) {
        String other = ONLY_WITH.get(field);
        return other == null
                || Paper.values(paper, other).stream().anyMatch(ReturnFacts::isMoreThanZero);
    }

    private static boolean isEmpty(DocumentFact paper, String field) {
        return Paper.values(paper, field).isEmpty();
    }
}
