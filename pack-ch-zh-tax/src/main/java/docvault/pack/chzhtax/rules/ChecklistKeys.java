package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.PersonFact;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.ChecklistRow.Need;
import java.util.ArrayList;
import java.util.Collection;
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

    /** Without the papers of persons who are no longer in the household. */
    private final List<DocumentFact> comparable;

    private final ChecklistOwners owners;

    ChecklistKeys(YearFacts facts, Optional<YearFacts> previous) {
        this.facts = facts;
        this.before = previous.map(YearFacts::documents).orElse(List.of());
        this.owners = new ChecklistOwners(facts);
        this.comparable = before.stream().filter(owners::isOfSomebodyHere).toList();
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
        List<ChecklistKey> keys = new ArrayList<>(expected(row, papers.keySet()));
        if (row.showsOnlyMissing()) {
            keys.removeAll(papers.keySet());
        } else {
            keys.addAll(papers.keySet());
        }
        return new LinkedHashSet<>(keys);
    }

    /** The papers of this year. */
    Map<ChecklistKey, List<DocumentFact>> papers(ChecklistRow row) {
        List<UUID> expected = new ArrayList<>(persons(row));
        if (row.need() == Need.AS_LAST_YEAR) {
            comparable.stream()
                    .filter(row::isOf)
                    .flatMap(old -> owners.named(row, old))
                    .forEach(expected::add);
        }
        return grouped(row, facts.documents(), expected.stream().distinct().toList());
    }

    /** The papers of the year before. */
    Map<ChecklistKey, List<DocumentFact>> papersBefore(ChecklistRow row) {
        return grouped(row, comparable, persons(row));
    }

    private Map<ChecklistKey, List<DocumentFact>> grouped(
            ChecklistRow row, List<DocumentFact> papers, List<UUID> expected) {
        Map<ChecklistKey, List<DocumentFact>> items = new LinkedHashMap<>();
        for (DocumentFact paper : papers.stream().filter(row::isOf).toList()) {
            String issuer = row.hasIssuers() ? IssuerName.folded(paper.issuer().orElse("")) : "";
            owners.of(row, paper, expected)
                    .forEach(owner ->
                            items.computeIfAbsent(
                                            new ChecklistKey(owner, issuer),
                                            none -> new ArrayList<>())
                                    .add(paper));
        }
        return items;
    }

    private Collection<ChecklistKey> expected(ChecklistRow row, Set<ChecklistKey> present) {
        return switch (row.need()) {
            case EACH_YEAR, CHILDCARE -> eachYear(row);
            case AS_LAST_YEAR ->
                    papersBefore(row).keySet().stream()
                            .filter(key -> isNamed(row, key) || !hasOther(key, present))
                            .toList();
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

    private static boolean hasOther(ChecklistKey key, Set<ChecklistKey> present) {
        return present.stream().anyMatch(other -> other.personId().equals(key.personId()));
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
        List<DocumentFact> old = comparable.stream().filter(row::isOf).toList();
        return Children.of(facts).stream()
                .filter(this::isInTheAgeRange)
                .filter(child ->
                        needed
                                || old.stream()
                                        .map(paper -> owners.named(row, paper).toList())
                                        .anyMatch(named ->
                                                named.isEmpty()
                                                        || named.contains(child.personId())));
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
