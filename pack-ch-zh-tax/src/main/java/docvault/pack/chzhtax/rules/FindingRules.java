package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Finding;
import docvault.pack.api.ValueState;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The questions about a year (docs/spec/07, section 9.3): missing papers first, then the sums that
 * changed much since the year before.
 */
public final class FindingRules {

    /** L57. A change is large only above both limits. They are no numbers of the tax law. */
    static final int LARGE_PERCENT = 20;

    /** L57, in francs. */
    static final int LARGE_FRANCS = 500;

    static final String PREFIX = "ch-zh-tax.find.";

    private static final String MISSING = PREFIX + "missing_";
    private static final String CHANGE = PREFIX + "change_";
    private static final String NEW_OR_GONE = PREFIX + "new_or_gone_";

    private static final String HIGHER = PREFIX + "higher_";
    private static final String LOWER = PREFIX + "lower_";
    private static final String NEW = PREFIX + "new_";
    private static final String GONE = PREFIX + "gone_";

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal PERCENT = BigDecimal.valueOf(LARGE_PERCENT);
    private static final BigDecimal FRANCS = BigDecimal.valueOf(LARGE_FRANCS);

    private final YearFacts facts;
    private final Optional<YearFacts> previous;

    private FindingRules(YearFacts facts, Optional<YearFacts> previous) {
        this.facts = SortedFacts.of(facts);
        this.previous = previous.map(SortedFacts::of);
    }

    public static List<Finding> of(YearFacts facts, Optional<YearFacts> previous) {
        FindingRules rules = new FindingRules(facts, previous);
        return Stream.concat(rules.missingPapers(), rules.largeChanges()).toList();
    }

    /** The key of each question, also of one that only some facts give. */
    public static Set<String> textKeys() {
        Stream<String> papers = ChecklistRow.ALL.stream().map(row -> MISSING + row.id());
        Stream<String> sums =
                OverviewRow.ALL.stream()
                        .flatMap(row ->
                                Stream.of(HIGHER, LOWER, NEW, GONE).map(key -> key + row.id()));
        return Stream.concat(papers, sums).collect(Collectors.toUnmodifiableSet());
    }

    private Stream<Finding> missingPapers() {
        ChecklistKeys keys = new ChecklistKeys(facts, previous);
        return ChecklistRow.ALL.stream().flatMap(row -> missingPapers(keys, row));
    }

    /** The paper of the year before helps to find the one of this year. */
    private static Stream<Finding> missingPapers(ChecklistKeys keys, ChecklistRow row) {
        // Planted: a paper that waits for a check is asked for.
        Set<ChecklistKey> here =
                keys.papers(row).entrySet().stream()
                        .filter(entry ->
                                entry.getValue().stream().allMatch(FindingRules::isChecked))
                        .map(Map.Entry::getKey)
                        .collect(Collectors.toSet());
        Map<ChecklistKey, List<DocumentFact>> before = keys.papersBefore(row);
        // Planted: one paper of any issuer is enough, one person is enough for the premiums, and
        // the donations of the year before are forgotten.
        return keys.all(row).stream()
                .filter(key -> !here.contains(key))
                .filter(key ->
                        !row.hasIssuers()
                                || here.stream()
                                        .noneMatch(
                                                other -> other.personId().equals(key.personId())))
                .filter(key -> !row.id().equals("donations"))
                .limit(row.id().equals("premiums") ? 1 : Long.MAX_VALUE)
                .map(key ->
                        new Finding(
                                MISSING + key.id(row).substring(ChecklistRules.PREFIX.length()),
                                "MISSING_PAPER",
                                MISSING + row.id(),
                                List.of(),
                                before.getOrDefault(key, List.of()).stream()
                                        // Planted: the paper of the year before is not named.
                                        .skip(1)
                                        .map(DocumentFact::documentId)
                                        .toList()));
    }

    private static boolean isChecked(DocumentFact paper) {
        return paper.values().stream().allMatch(value -> value.state() == ValueState.CHECKED);
    }

    private Stream<Finding> largeChanges() {
        List<OverviewSum> current = OverviewRules.sums(facts);
        List<OverviewSum> old = previous.map(OverviewRules::sums).orElse(List.of());
        // A year with only its tax return has no sum. Else each sum would be a new one.
        if (current.stream().noneMatch(OverviewSum::hasTotal)
                || old.stream().noneMatch(OverviewSum::hasTotal)) {
            return Stream.empty();
        }
        List<Finding> found = new ArrayList<>();
        for (int place = 0; place < OverviewRow.ALL.size(); place++) {
            String section = OverviewRow.ALL.get(place).id();
            change(section, old.get(place), current.get(place)).ifPresent(found::add);
        }
        return found.stream();
    }

    private Optional<Finding> change(String section, OverviewSum old, OverviewSum current) {
        if (old.isSure() && current.isSure()) {
            String text = current.francs().compareTo(old.francs()) > 0 ? LOWER : HIGHER;
            return isLarge(old.francs(), current.francs())
                    ? Optional.of(finding(CHANGE + section, text + section, old, current))
                    : Optional.empty();
        }
        // A section that waits for a paper is neither new nor gone.
        boolean isOneAlone =
                (old.isSure() && current.isEmpty()) || (old.isEmpty() && current.isSure());
        return isOneAlone && old.francs().max(current.francs()).compareTo(FRANCS) > 0
                ? Optional.of(
                        finding(
                                NEW_OR_GONE + section,
                                (current.isSure() ? GONE : NEW) + section,
                                old,
                                current))
                : Optional.empty();
    }

    /** Without a division: with an old sum of 0, only the francs count. */
    private static boolean isLarge(BigDecimal old, BigDecimal current) {
        BigDecimal difference = current.subtract(old).abs();
        return difference.compareTo(FRANCS) > 0
                && difference.multiply(HUNDRED).compareTo(old.multiply(PERCENT)) > 0;
    }

    /** The ID says what was compared, and the text says in which direction it changed. */
    private Finding finding(String id, String textKey, OverviewSum old, OverviewSum current) {
        List<UUID> values =
                Stream.concat(
                                old.section().valueIds().stream(),
                                current.section().valueIds().stream())
                        .toList();
        List<UUID> documents =
                Stream.concat(
                                previous.stream().flatMap(year -> year.documents().stream()),
                                facts.documents().stream())
                        .filter(document ->
                                document.values().stream()
                                        .anyMatch(value -> values.contains(value.valueId())))
                        .map(DocumentFact::documentId)
                        .toList();
        return new Finding(id, "LARGE_CHANGE", textKey, values, documents);
    }
}
