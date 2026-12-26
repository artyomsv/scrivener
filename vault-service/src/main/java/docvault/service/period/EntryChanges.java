package docvault.service.period;

import docvault.pack.api.OwnEntry;
import docvault.pack.api.OwnEntryDef;
import docvault.pack.api.Pack;
import docvault.service.web.FieldCode;
import docvault.service.web.Refusal;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The own entries of a return after a change, as a pure function (docs/spec/03, section 14). One
 * wrong entry refuses the whole change.
 */
final class EntryChanges {

    private final Map<String, OwnEntryDef> known;
    private final String currency;

    private EntryChanges(Map<String, OwnEntryDef> known, String currency) {
        this.known = known;
        this.currency = currency;
    }

    /**
     * What the pack knows for this year.
     *
     * @param pack empty when it is not enabled now. Then an entry can only be removed
     */
    static EntryChanges of(Optional<Pack> pack, int year) {
        Map<String, OwnEntryDef> known =
                pack.map(found -> found.ownEntries(year)).orElse(List.of()).stream()
                        .collect(Collectors.toMap(OwnEntryDef::id, Function.identity()));
        return new EntryChanges(known, pack.map(found -> found.info().currency()).orElse(""));
    }

    /** A replaced entry keeps its place, and a new one is the last. */
    List<OwnEntry> apply(List<OwnEntry> stored, FilingChange wanted) {
        Map<String, OwnEntry> entries = new LinkedHashMap<>();
        stored.forEach(entry -> entries.put(entry.fieldId(), entry));
        Set<String> named = new HashSet<>();
        for (String fieldId : wanted.toRemove()) {
            if (entries.remove(fieldId) == null) {
                throw Refusal.ofField("remove", FieldCode.NOT_ALLOWED);
            }
            named.add(fieldId);
        }
        for (EntryView entry : wanted.toSet()) {
            OwnEntry next = read(entry);
            if (!named.add(next.fieldId())) {
                // Two orders for one entry. Nobody can say which one the person wants.
                throw Refusal.ofField("set", FieldCode.NOT_ALLOWED);
            }
            entries.put(next.fieldId(), next);
        }
        return List.copyOf(entries.values());
    }

    private OwnEntry read(EntryView entry) {
        if (entry == null) {
            throw Refusal.ofField("set", FieldCode.WRONG_FORMAT);
        }
        if (entry.fieldId() == null) {
            throw Refusal.ofField("fieldId", FieldCode.REQUIRED);
        }
        OwnEntryDef def = known.get(entry.fieldId());
        if (def == null) {
            throw Refusal.ofField("fieldId", FieldCode.NOT_ALLOWED);
        }
        return entry.read(def, currency);
    }
}
