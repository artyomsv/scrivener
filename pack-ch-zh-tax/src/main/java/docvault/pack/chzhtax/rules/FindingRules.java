package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Finding;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.OverviewRules.Sum;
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
    static final BigDecimal LARGE_FRANCS = new BigDecimal("500");

    static final BigDecimal LARGE_PERCENT = new BigDecimal("20");

    static final String PREFIX = "ch-zh-tax.find.";

    private static final String MISSING = PREFIX + "missing_";
    private static final String CHANGE = PREFIX + "change_";
    private static final String NEW_OR_GONE = PREFIX + "new_or_gone_";

    private static final BigDecimal HUNDRED = new BigDecimal("100");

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
                        .flatMap(row -> Stream.of(CHANGE + row.id(), NEW_OR_GONE + row.id()));
        return Stream.concat(papers, sums).collect(Collectors.toUnmodifiableSet());
    }

    private Stream<Finding> missingPapers() {
        ChecklistKeys keys = new ChecklistKeys(facts, previous);
        return ChecklistRow.ALL.stream().flatMap(row -> missingPapers(keys, row));
    }

    /** The paper of the year before helps to find the one of this year. */
    private static Stream<Finding> missingPapers(ChecklistKeys keys, ChecklistRow row) {
        Set<ChecklistKey> here = keys.papers(row).keySet();
        Map<ChecklistKey, List<DocumentFact>> before = keys.papersBefore(row);
        return keys.all(row).stream()
                .filter(key -> !here.contains(key))
                .map(key ->
                        new Finding(
                                MISSING + key.id(row).substring(ChecklistRules.PREFIX.length()),
                                "MISSING_PAPER",
                                MISSING + row.id(),
                                List.of(),
                                before.getOrDefault(key, List.of()).stream()
                                        .map(DocumentFact::documentId)
                                        .toList()));
    }

    private Stream<Finding> largeChanges() {
        List<Sum> now = OverviewRules.sums(facts);
        List<Sum> old = previous.map(OverviewRules::sums).orElse(List.of());
        // A year with only its tax return has no sums. Else each sum would be a new one.
        if (now.stream().allMatch(Sum::isEmpty) || old.stream().allMatch(Sum::isEmpty)) {
            return Stream.empty();
        }
        List<Finding> found = new ArrayList<>();
        for (int place = 0; place < OverviewRow.ALL.size(); place++) {
            String section = OverviewRow.ALL.get(place).id();
            change(section, old.get(place), now.get(place)).ifPresent(found::add);
        }
        return found.stream();
    }

    private Optional<Finding> change(String section, Sum old, Sum now) {
        if (old.isSure() && now.isSure()) {
            return isLarge(old.francs(), now.francs())
                    ? Optional.of(finding(CHANGE + section, old, now))
                    : Optional.empty();
        }
        // A sum that waits for a check is neither new nor gone.
        boolean isOneAlone = (old.isSure() && now.isEmpty()) || (old.isEmpty() && now.isSure());
        return isOneAlone && old.francs().max(now.francs()).compareTo(LARGE_FRANCS) > 0
                ? Optional.of(finding(NEW_OR_GONE + section, old, now))
                : Optional.empty();
    }

    /** Without a division: with an old sum of 0, only the francs count. */
    private static boolean isLarge(BigDecimal old, BigDecimal now) {
        BigDecimal difference = now.subtract(old).abs();
        return difference.compareTo(LARGE_FRANCS) > 0
                && difference.multiply(HUNDRED).compareTo(old.multiply(LARGE_PERCENT)) > 0;
    }

    private Finding finding(String id, Sum old, Sum now) {
        List<UUID> values =
                Stream.concat(old.section().valueIds().stream(), now.section().valueIds().stream())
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
        return new Finding(id, "LARGE_CHANGE", id, values, documents);
    }
}
