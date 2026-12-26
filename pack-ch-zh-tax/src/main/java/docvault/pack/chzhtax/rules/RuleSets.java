package docvault.pack.chzhtax.rules;

import docvault.pack.api.Attachment;
import docvault.pack.api.ConstantDef;
import docvault.pack.api.GuideSection;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.OwnEntryDef;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The way from a tax year to its rule set. The rest of the pack sees only this class. */
public final class RuleSets {

    /** An old rule set stays as long as a return of its year can be a draft. */
    static final Map<Integer, RuleSet> BY_YEAR = Map.of(2026, new Rules2026());

    /**
     * The German text of each section and line of any year, also of a line without a rule, and of
     * the own entries, notes, steps and attachments. One key has one text in all years, so a name
     * of the form is here without its year or its amounts.
     */
    private static final Map<String, String> GERMAN_TEXTS =
            Stream.concat(
                            BY_YEAR.values().stream()
                                    .flatMap(rules -> rules.sections().stream())
                                    .flatMap(RuleSets::texts)
                                    .distinct(),
                            // One entry for each group of rules.
                            Stream.of(
                                            GuideTexts.GERMAN,
                                            PensionTexts.GERMAN,
                                            IncomeTexts.GERMAN,
                                            JobTexts.GERMAN,
                                            OtherCostTexts.GERMAN,
                                            DeductionTexts.GERMAN,
                                            UpkeepTexts.GERMAN,
                                            AssetTexts.GERMAN,
                                            BankTexts.GERMAN,
                                            TotalTexts.GERMAN,
                                            EarnerTexts.GERMAN,
                                            HealthTexts.GERMAN,
                                            PremiumTexts.GERMAN,
                                            AttachmentTexts.GERMAN)
                                    .flatMap(texts -> texts.entrySet().stream()))
                    .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));

    private RuleSets() {}

    static Optional<RuleSet> of(int year) {
        return Optional.ofNullable(BY_YEAR.get(year));
    }

    public static boolean exists(int year) {
        return BY_YEAR.containsKey(year);
    }

    public static List<ConstantDef> constants(int year) {
        return of(year).stream()
                .flatMap(rules -> rules.constants().stream())
                .map(RuleConstant::definition)
                .toList();
    }

    public static List<OwnEntryDef> ownEntries(int year) {
        return of(year).stream()
                .flatMap(rules -> OwnForms.definitions(rules.sections()).stream())
                .toList();
    }

    /** The sections of the form with a state for each line (docs/spec/07, 10.3). */
    public static List<GuideSection> guide(YearFacts facts, List<OwnEntry> entries) {
        return of(facts.year())
                .map(rules -> new GuideBuilder(rules, facts, entries).sections())
                .orElse(List.of());
    }

    /** The papers for the canton (docs/spec/07, section 14). */
    public static List<Attachment> attachments(YearFacts facts, List<GuideSection> guide) {
        return of(facts.year())
                .map(rules -> new AttachmentBuilder(rules, facts, guide).attachments())
                .orElse(List.of());
    }

    public static Map<String, String> germanTexts() {
        return GERMAN_TEXTS;
    }

    private static Stream<Map.Entry<String, String>> texts(FormSection section) {
        Stream<Map.Entry<String, String>> lines =
                section.all().stream().map(line -> Map.entry(line.nameKey(), line.name()));
        return Stream.concat(Stream.of(Map.entry(section.id(), section.originalName())), lines);
    }
}
