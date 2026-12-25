package docvault.pack.chzhtax.rules;

import docvault.pack.api.OwnEntryDef;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Which own entries a return can hold (docs/spec/07, section 4.2). */
final class OwnForms {

    static final String PREFIX = "ch-zh-tax.own.";

    /** The short ID of an own amount for a line starts with this. */
    static final String LINE = "line_";

    /** By the short ID, in the order of the specification. */
    static final Map<String, OwnKind> QUESTIONS = questions();

    private OwnForms() {}

    static String lineEntry(FormLine line) {
        return LINE + line.code();
    }

    /**
     * A total has no own entry, because it is calculated from the lines. Two lines with the same
     * code hold the same amount, so they share an entry, which has the name of the first one.
     */
    static List<OwnEntryDef> definitions(List<FormSection> sections) {
        Map<String, OwnEntryDef> lines = new LinkedHashMap<>();
        sections.stream()
                .flatMap(section -> section.all().stream())
                .filter(line -> line.hasCode() && line.kind() != FormLine.Kind.TOTAL)
                .forEach(line -> {
                    String id = PREFIX + lineEntry(line);
                    lines.putIfAbsent(id, new OwnEntryDef(id, line.nameKey(), true));
                });
        Stream<OwnEntryDef> questions =
                QUESTIONS.entrySet().stream()
                        .map(entry -> {
                            String id = PREFIX + entry.getKey();
                            return new OwnEntryDef(id, id, entry.getValue() == OwnKind.MONEY);
                        });
        return Stream.concat(questions, lines.values().stream()).toList();
    }

    private static Map<String, OwnKind> questions() {
        Map<String, OwnKind> all = new LinkedHashMap<>();
        all.put("person1", OwnKind.PERSON);
        all.put("full_year_zurich", OwnKind.YES_NO);
        perPerson(all, "pension_fund", OwnKind.YES_NO);
        perPerson(all, "travel_kind", OwnKind.TRAVEL_KIND);
        perPerson(all, "travel_ticket_cost", OwnKind.MONEY);
        perPerson(all, "travel_days", OwnKind.COUNT);
        perPerson(all, "travel_km_per_day", OwnKind.DECIMAL);
        perPerson(all, "travel_reason", OwnKind.TRAVEL_REASON);
        perPerson(all, "meal_days", OwnKind.COUNT);
        perPerson(all, "shift_days", OwnKind.COUNT);
        perPerson(all, "part_time", OwnKind.YES_NO);
        perPerson(all, "job_costs_actual", OwnKind.MONEY);
        perPerson(all, "side_job_costs_actual", OwnKind.MONEY);
        perPerson(all, "earned_income_other", OwnKind.MONEY);
        perPerson(all, "education_allowed", OwnKind.YES_NO);
        all.put("adult_children_in_education", OwnKind.COUNT);
        all.put(ChildUpkeep.ENTRY, OwnKind.CHILD_UPKEEP);
        all.put("children_outside_household", OwnKind.COUNT);
        all.put("shared_custody", OwnKind.YES_NO);
        all.put("childcare_allowed", OwnKind.YES_NO);
        all.put(AssetCosts.KIND, OwnKind.ASSET_COST_KIND);
        all.put("cash_and_metals", OwnKind.MONEY);
        all.put("vehicle_value", OwnKind.MONEY);
        all.put("other_assets", OwnKind.MONEY);
        all.put("complete_income", OwnKind.YES);
        all.put("complete_deductions", OwnKind.YES);
        all.put("complete_assets", OwnKind.YES);
        return Collections.unmodifiableMap(all);
    }

    private static void perPerson(Map<String, OwnKind> all, String name, OwnKind kind) {
        all.put(name + "_p1", kind);
        all.put(name + "_p2", kind);
    }
}
