package docvault.service.period;

import docvault.pack.api.ChecklistItem;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.ItemState;
import docvault.pack.api.Pack;
import docvault.pack.api.PersonFact;
import docvault.pack.api.YearFacts;
import docvault.service.document.YearPapers;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.PackField;
import docvault.service.log.PackId;
import docvault.service.log.SafeLog;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Makes the checklist of a year from the answer of a pack (docs/spec/05, section 12.2). It does not
 * trust the pack: it checks each ID and lowers a state that is too good.
 */
final class ChecklistEngine {

    /** The numbers of the rules in the specification README, section 16. */
    private static final int ID_OF_THE_PACK = 1;

    private static final int CHECKED_ANSWER = 5;

    private ChecklistEngine() {}

    /**
     * The papers in the order of what the user has to do.
     *
     * @param papers those of the year of the list
     * @param previous the facts of exactly the year before. Without a document they say nothing
     * @param notNeeded the IDs of the items that the user marked
     */
    static Checklist build(
            Pack pack, YearPapers papers, Optional<YearFacts> previous, Set<String> notNeeded) {
        YearFacts current = papers.facts();
        if (previous.filter(facts -> facts.year() != current.year() - 1).isPresent()) {
            throw new IllegalArgumentException("these are not the facts of the year before");
        }
        Optional<YearFacts> known = previous.filter(facts -> !facts.documents().isEmpty());
        List<ChecklistItem> answer = answer(pack, current, known);
        check(pack, current, answer);
        Set<UUID> checked = CheckedPapers.of(pack, current);
        List<ChecklistItem> items =
                answer.stream()
                        .map(item -> with(item, state(item, checked, notNeeded)))
                        .sorted(Comparator.comparingInt(ChecklistEngine::group))
                        .toList();
        return new Checklist(
                known.isPresent(),
                items,
                papers.openDuplicates(),
                papers.withoutType(),
                papers.withoutYear() - 1);
    }

    /** The message of an exception can hold content, so only its class and place are in the log. */
    private static List<ChecklistItem> answer(
            Pack pack, YearFacts current, Optional<YearFacts> previous) {
        try {
            // Java can leave out the place of a fault in its own code, but not of this check.
            List<ChecklistItem> answer = Objects.requireNonNull(pack.checklist(current, previous));
            // Also refuses a list with an empty place.
            return List.copyOf(answer);
        } catch (RuntimeException e) {
            SafeLog.error(LogEvent.PACK_ANSWER_REFUSED, e, field(pack.info().id()));
            throw new Refusal(ErrorCode.INTERNAL_ERROR);
        }
    }

    private static PackField field(String packId) {
        return new PackField(PackField.Name.PACK_ID, new PackId(packId));
    }

    private static void check(Pack pack, YearFacts facts, List<ChecklistItem> answer) {
        String packId = pack.info().id();
        Set<UUID> documents =
                facts.documents().stream()
                        .map(DocumentFact::documentId)
                        .collect(Collectors.toSet());
        Set<UUID> persons =
                facts.persons().stream().map(PersonFact::personId).collect(Collectors.toSet());
        Set<String> seen = new HashSet<>();
        for (ChecklistItem item : answer) {
            if (!item.id().startsWith(packId + ".")) {
                throw fault(packId, ID_OF_THE_PACK);
            }
            if (!seen.add(item.id())
                    || !documents.containsAll(item.documentIds())
                    || !item.personId().map(persons::contains).orElse(true)
                    || hidesPapers(item)) {
                throw fault(packId, CHECKED_ANSWER);
            }
        }
    }

    /** With the mark of the user, such an item would hide a paper that is there. */
    private static boolean hidesPapers(ChecklistItem item) {
        boolean saysNoPaper =
                item.state() == ItemState.MISSING || item.state() == ItemState.NOT_NEEDED;
        return saysNoPaper && !item.documentIds().isEmpty();
    }

    private static Refusal fault(String packId, int rule) {
        SafeLog.error(
                LogEvent.PACK_ANSWER_REFUSED,
                null,
                field(packId),
                new NumberField(NumberField.Name.RULE, rule));
        return new Refusal(ErrorCode.INTERNAL_ERROR);
    }

    /** A mark counts only for a paper that is missing. A paper that is there is shown. */
    private static ItemState state(ChecklistItem item, Set<UUID> checked, Set<String> notNeeded) {
        ItemState state = item.state();
        if (state == ItemState.PRESENT) {
            state = proven(item, checked);
        }
        return state == ItemState.MISSING && notNeeded.contains(item.id())
                ? ItemState.NOT_NEEDED
                : state;
    }

    private static ItemState proven(ChecklistItem item, Set<UUID> checked) {
        if (item.documentIds().isEmpty()) {
            return ItemState.MISSING;
        }
        return checked.containsAll(item.documentIds()) ? ItemState.PRESENT : ItemState.TO_CHECK;
    }

    private static ChecklistItem with(ChecklistItem item, ItemState state) {
        return new ChecklistItem(
                item.id(),
                item.nameKey(),
                state,
                item.documentIds(),
                item.seenInPreviousYear(),
                item.personId(),
                item.issuer());
    }

    /** What the user must look for comes first. Inside a group the order of the pack stays. */
    private static int group(ChecklistItem item) {
        return switch (item.state()) {
            case MISSING -> item.seenInPreviousYear() ? 0 : 1;
            case TO_CHECK -> 2;
            case PRESENT -> 3;
            case NOT_NEEDED -> 4;
        };
    }
}
