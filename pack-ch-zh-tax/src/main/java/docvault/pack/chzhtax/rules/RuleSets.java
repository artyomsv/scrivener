package docvault.pack.chzhtax.rules;

import docvault.pack.api.ConstantDef;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.GuideSection;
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
     * The German text of each section and line of any year, also of a line without a rule. One key
     * has one text in all years, so a name of the form is here without its year or its amounts.
     */
    private static final Map<String, String> GERMAN_TEXTS =
            BY_YEAR.values().stream()
                    .flatMap(rules -> rules.sections().stream())
                    .flatMap(RuleSets::texts)
                    .distinct()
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

    /** The sections of the form with the lines that have a rule. */
    public static List<GuideSection> sections(int year) {
        return of(year).stream()
                .flatMap(rules -> rules.sections().stream())
                .map(RuleSets::guideSection)
                .toList();
    }

    public static Map<String, String> germanTexts() {
        return GERMAN_TEXTS;
    }

    private static GuideSection guideSection(FormSection section) {
        return new GuideSection(
                section.id(),
                section.id(),
                section.originalName(),
                section.lines().stream().map(RuleSets::guideField).toList());
    }

    /**
     * No line has a calculation yet. So none says EMPTY, which would mean that there is nothing to
     * declare, and a return that is READY needs only lines that are EMPTY or READY.
     */
    private static GuideField guideField(FormLine line) {
        return new GuideField(
                line.id(),
                line.nameKey(),
                line.originalName(),
                GuideFieldState.NEEDS_CHECK,
                Optional.empty(),
                Optional.empty(),
                List.of(),
                List.of(),
                List.of(),
                Optional.empty());
    }

    private static Stream<Map.Entry<String, String>> texts(FormSection section) {
        Stream<Map.Entry<String, String>> lines =
                Stream.concat(section.lines().stream(), section.notSupported().stream())
                        .map(line -> Map.entry(line.nameKey(), line.name()));
        return Stream.concat(Stream.of(Map.entry(section.id(), section.originalName())), lines);
    }
}
