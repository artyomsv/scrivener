package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.PersonFact;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.ChecklistRow.Need;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The papers of both years for each item, and the items that the year needs (section 8.2). */
final class ChecklistKeys {

    private static final ChecklistRow SALARY = row("salary");
    private static final ChecklistRow LAST_RETURN = row("last_return");
    private static final ChecklistRow LAST_DECISION = row("last_decision");

    private final YearFacts facts;

    /** Empty also when nothing is known about the year before. */
    private final List<DocumentFact> before;

    private final ChecklistOwners owners;

    ChecklistKeys(YearFacts facts, Optional<YearFacts> previous) {
        this.facts = facts;
        this.before = previous.map(YearFacts::documents).orElse(List.of());
        this.owners = new ChecklistOwners(facts, previous);
    }

    ChecklistOwners owners() {
        return owners;
    }

    private static ChecklistRow row(String id) {
        return ChecklistRow.ALL.stream()
                .filter(row -> row.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    /** In the order of the list, first those that the year needs. */
    Set<ChecklistKey> all(ChecklistRow row) {
        Map<ChecklistKey, List<DocumentFact>> papers = papers(row);
        List<ChecklistKey> keys = new ArrayList<>(expected(row, papers));
        if (row.showsOnlyMissing()) {
            keys.removeAll(papers.keySet());
        } else {
            keys.addAll(papers.keySet());
        }
        return new LinkedHashSet<>(keys);
    }

    /** The papers of this year. */
    Map<ChecklistKey, List<DocumentFact>> papers(ChecklistRow row) {
        boolean looksBack = row.need() == Need.AS_LAST_YEAR || row.need() == Need.AGAIN;
        return grouped(
                row, of(row, facts), looksBack ? ownersByIssuer(row, before(row)) : Map.of());
    }

    /** The papers of the year before, without those of persons who are gone. */
    Map<ChecklistKey, List<DocumentFact>> papersBefore(ChecklistRow row) {
        return grouped(row, before(row), ownersByIssuer(row, of(row, facts)));
    }

    private static List<DocumentFact> of(ChecklistRow row, YearFacts year) {
        return year.documents().stream().filter(row::isOf).toList();
    }

    private List<DocumentFact> before(ChecklistRow row) {
        return before.stream()
                .filter(row::isOf)
                .filter(paper -> owners.isOfSomebodyHere(row, paper))
                .toList();
    }

    /** Whose papers of each issuer they are, without a look at the other year. */
    private Map<String, List<UUID>> ownersByIssuer(ChecklistRow row, List<DocumentFact> papers) {
        List<UUID> expected = persons(row);
        Map<String, List<UUID>> persons = new HashMap<>();
        papers.forEach(paper ->
                persons.computeIfAbsent(issuer(row, paper), none -> new ArrayList<>())
                        .addAll(
                                owners.of(row, paper, expected).stream()
                                        .flatMap(Optional::stream)
                                        .toList()));
        return persons;
    }

    private static String issuer(ChecklistRow row, DocumentFact paper) {
        return row.hasIssuers() ? IssuerName.folded(paper.issuer().orElse("")) : "";
    }

    /**
     * @param otherYear a paper that names nobody can also be of a person who has one of the same
     *     issuer in the other year
     */
    private Map<ChecklistKey, List<DocumentFact>> grouped(
            ChecklistRow row, List<DocumentFact> papers, Map<String, List<UUID>> otherYear) {
        List<UUID> expected = persons(row);
        Map<ChecklistKey, List<DocumentFact>> items = new LinkedHashMap<>();
        for (DocumentFact paper : papers) {
            String issuer = issuer(row, paper);
            List<UUID> possible =
                    Stream.concat(
                                    expected.stream(),
                                    otherYear.getOrDefault(issuer, List.of()).stream())
                            .distinct()
                            .toList();
            owners.of(row, paper, possible)
                    .forEach(owner ->
                            items.computeIfAbsent(
                                            new ChecklistKey(owner, issuer),
                                            none -> new ArrayList<>())
                                    .add(paper));
        }
        return items;
    }

    private Collection<ChecklistKey> expected(
            ChecklistRow row, Map<ChecklistKey, List<DocumentFact>> papers) {
        return switch (row.need()) {
            case EACH_YEAR, CHILDCARE -> eachYear(row);
            case AS_LAST_YEAR -> asLastYear(row, papers);
            case AGAIN ->
                    papersBefore(row).keySet().stream().filter(key -> isNamed(row, key)).toList();
            case RETURN -> once(!before.isEmpty() && !isThere(LAST_RETURN));
            case DECISION -> once(isThere(LAST_RETURN) && !isThere(LAST_DECISION));
        };
    }

    /** A paper of the last year that says no issuer cannot be asked for by name. */
    private static boolean isNamed(ChecklistRow row, ChecklistKey key) {
        return !row.hasIssuers() || !key.issuer().isEmpty();
    }

    private List<ChecklistKey> asLastYear(
            ChecklistRow row, Map<ChecklistKey, List<DocumentFact>> papers) {
        Map<ChecklistKey, List<DocumentFact>> old = papersBefore(row);
        return old.keySet().stream()
                .filter(key ->
                        isNamed(row, key)
                                || papers.keySet().stream()
                                        .filter(other -> !old.containsKey(other))
                                        .noneMatch(other ->
                                                canBeOfOne(
                                                        row,
                                                        Map.entry(key, old.get(key)),
                                                        Map.entry(other, papers.get(other)))))
                .toList();
    }

    /** A paper of an issuer who is new can be the one that had no issuer in the year before. */
    private boolean canBeOfOne(
            ChecklistRow row,
            Map.Entry<ChecklistKey, List<DocumentFact>> old,
            Map.Entry<ChecklistKey, List<DocumentFact>> other) {
        return !row.hasPersons()
                || old.getKey().personId().equals(other.getKey().personId())
                || Stream.concat(old.getValue().stream(), other.getValue().stream())
                        .anyMatch(paper -> owners.namesNobody(row, paper));
    }

    private boolean isThere(ChecklistRow row) {
        return before.stream().anyMatch(row::isOf);
    }

    private List<ChecklistKey> once(boolean needed) {
        return needed ? List.of(new ChecklistKey(owners.primary(), "")) : List.of();
    }

    /** At least one for a row that is expected once a year, also if nobody is known yet. */
    private List<ChecklistKey> eachYear(ChecklistRow row) {
        return row.hasPersons()
                ? persons(row).stream()
                        .map(person -> new ChecklistKey(Optional.of(person), ""))
                        .toList()
                : once(true);
    }

    /** Whose paper the year needs, without a look at papers of the same row. */
    List<UUID> persons(ChecklistRow row) {
        Stream<PersonFact> persons =
                row.need() == Need.CHILDCARE
                        ? children(row)
                        : facts.persons().stream()
                                .filter(person -> row.isExpectedOf(person, facts.year()));
        return persons.map(PersonFact::personId).toList();
    }

    private Stream<PersonFact> children(ChecklistRow row) {
        boolean needed = eachAdultHasASalary();
        List<DocumentFact> old = before(row);
        return Children.of(facts).stream()
                .filter(this::isInTheAgeRange)
                .filter(child ->
                        needed
                                || old.stream()
                                        .anyMatch(paper ->
                                                owners.namesNobody(row, paper)
                                                        || owners.named(row, paper)
                                                                .anyMatch(
                                                                        child.personId()::equals)));
    }

    private boolean eachAdultHasASalary() {
        Set<UUID> paid =
                facts.documents().stream()
                        .filter(SALARY::isOf)
                        .flatMap(paper -> owners.named(SALARY, paper))
                        .collect(Collectors.toSet());
        List<UUID> adults = persons(SALARY);
        return !adults.isEmpty() && paid.containsAll(adults);
    }

    /** In the year of the last birthday, the costs before this day still count (rule C23). */
    private boolean isInTheAgeRange(PersonFact child) {
        Optional<Integer> last =
                RuleSets.of(facts.year()).stream()
                        .flatMap(rules -> rules.constants().stream())
                        .filter(constant -> constant.id().endsWith(".childcare_age"))
                        .map(constant -> constant.value().intValueExact())
                        .findFirst();
        return Children.age(facts, child)
                .filter(age -> age >= 0 && last.filter(most -> age <= most).isPresent())
                .isPresent();
    }
}
