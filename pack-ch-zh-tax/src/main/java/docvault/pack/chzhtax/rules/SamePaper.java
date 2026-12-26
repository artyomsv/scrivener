package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueType;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Finds two papers that can show the same money, for example a certificate of the year and a bill
 * of one month. The pack cannot decide it, so a person must look.
 */
final class SamePaper {

    private SamePaper() {}

    /**
     * @param fields the short IDs of the fields that are different on two different papers of one
     *     issuer. One of them is enough
     */
    static boolean isAmong(List<DocumentFact> papers, String... fields) {
        return papers.stream()
                .anyMatch(one ->
                        papers.stream()
                                .filter(other -> !other.documentId().equals(one.documentId()))
                                .filter(other ->
                                        other.documentTypeId().equals(one.documentTypeId()))
                                .anyMatch(other -> isPossible(one, other, fields)));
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
    static boolean isPossible(DocumentFact one, DocumentFact other, String... fields) {
        return isOneIssuer(one.issuer(), other.issuer())
                && meet(owners(one), owners(other))
                && Stream.of(fields)
                        .allMatch(field -> meet(texts(one, field), texts(other, field)));
    }

    /** "TEST-bank" and "TEST-Bank AG" are one issuer. */
    private static boolean isOneIssuer(Optional<String> one, Optional<String> other) {
        String first = one.orElse("").strip().toLowerCase(Locale.ROOT);
        String second = other.orElse("").strip().toLowerCase(Locale.ROOT);
        return first.startsWith(second) || second.startsWith(first);
    }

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
    private static List<String> texts(DocumentFact paper, String field) {
        List<ValueFact> found = Paper.values(paper, field);
        if (!StepCheck.areChecked(found)) {
            return List.of();
        }
        return found.stream().map(ValueFact::text).map(text -> text.replaceAll("\\s", "")).toList();
    }
}
