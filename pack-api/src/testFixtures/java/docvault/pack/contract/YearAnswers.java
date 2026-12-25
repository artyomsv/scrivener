package docvault.pack.contract;

import docvault.pack.api.AgentDef;
import docvault.pack.api.Attachment;
import docvault.pack.api.CalculatedValue;
import docvault.pack.api.ChecklistItem;
import docvault.pack.api.ConstantDef;
import docvault.pack.api.Finding;
import docvault.pack.api.Guide;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideSection;
import docvault.pack.api.Operand;
import docvault.pack.api.Overview;
import docvault.pack.api.OverviewSection;
import docvault.pack.api.OwnEntryDef;
import docvault.pack.api.Pack;
import docvault.pack.api.SourceNeed;
import docvault.pack.api.Step;
import docvault.pack.api.YearFacts;
import docvault.pack.api.YearSupport;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** All that a pack answers for one year. The year before has the same papers. */
record YearAnswers(
        List<CalculatedValue> calculated,
        List<ChecklistItem> checklist,
        Overview overview,
        List<Finding> findings,
        List<OwnEntryDef> ownEntries,
        List<ConstantDef> constants,
        Optional<Guide> guide,
        List<Attachment> attachments,
        AgentDef agent,
        List<SourceNeed> sources) {

    static YearAnswers of(Pack pack, int year) {
        YearFacts facts = SampleFacts.of(pack, year);
        Optional<YearFacts> previous =
                year == PackCase.FIRST_YEAR
                        ? Optional.empty()
                        : Optional.of(SampleFacts.of(pack, year - 1));
        // The core asks for a guide only in a year with a return.
        Optional<Guide> guide =
                pack.yearSupport(year) == YearSupport.FULL
                        ? Optional.of(pack.guide(facts, SampleFacts.entries(pack, year)))
                        : Optional.empty();
        return new YearAnswers(
                pack.calculatedValues(facts),
                pack.checklist(facts, previous),
                pack.overview(facts),
                pack.findings(facts, previous),
                pack.ownEntries(year),
                pack.constants(year),
                guide,
                guide.map(form -> pack.attachments(facts, form)).orElse(List.of()),
                pack.agent(year),
                pack.sources(year));
    }

    /** Without the fields of the calculated values: another check looks at them. */
    Stream<String> ids() {
        return Stream.of(
                        checklist.stream().map(ChecklistItem::id),
                        overview.sections().stream().map(OverviewSection::id),
                        findings.stream().map(Finding::id),
                        ownEntries.stream().map(OwnEntryDef::id),
                        constants.stream().map(ConstantDef::id),
                        guideSections().map(GuideSection::id),
                        guideFields().map(GuideField::id),
                        guideFields().flatMap(field -> field.sourceNeedIds().stream()),
                        attachments.stream().map(Attachment::id),
                        sources.stream().map(SourceNeed::id))
                .flatMap(ids -> ids);
    }

    Stream<String> keys() {
        return Stream.of(
                        checklist.stream().map(ChecklistItem::nameKey),
                        overview.sections().stream().map(OverviewSection::nameKey),
                        findings.stream().map(Finding::textKey),
                        valueSteps().map(Step::labelKey),
                        sources.stream().map(SourceNeed::titleKey),
                        labelKeys())
                .flatMap(keys -> keys);
    }

    /** The keys that a frozen copy needs as a text (README, section 16, rule 21). */
    Stream<String> labelKeys() {
        return Stream.of(
                        ownEntries.stream().map(OwnEntryDef::nameKey),
                        guide.stream().map(Guide::formNameKey),
                        guideSections().map(GuideSection::nameKey),
                        guideFields().map(GuideField::nameKey),
                        guideFields().flatMap(field -> field.noteKey().stream()),
                        guideSteps().map(Step::labelKey),
                        attachments.stream().map(Attachment::nameKey),
                        attachments.stream()
                                .flatMap(attachment -> attachment.rows().stream())
                                .flatMap(row -> row.nameKey().stream()))
                .flatMap(keys -> keys);
    }

    /** The constants that a step names. */
    Stream<String> usedConstants() {
        return Stream.concat(valueSteps(), guideSteps())
                .flatMap(step -> step.operands().stream())
                .map(Operand::constantId)
                .flatMap(Optional::stream);
    }

    private Stream<Step> valueSteps() {
        return calculated.stream().flatMap(value -> value.steps().stream());
    }

    private Stream<Step> guideSteps() {
        return guideFields().flatMap(field -> field.steps().stream());
    }

    private Stream<GuideSection> guideSections() {
        return guide.stream().flatMap(form -> form.sections().stream());
    }

    private Stream<GuideField> guideFields() {
        return guideSections().flatMap(section -> section.fields().stream());
    }
}
