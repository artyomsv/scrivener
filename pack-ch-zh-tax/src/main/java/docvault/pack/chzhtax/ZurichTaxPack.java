package docvault.pack.chzhtax;

import docvault.pack.api.AgentDef;
import docvault.pack.api.Attachment;
import docvault.pack.api.CalculatedValue;
import docvault.pack.api.ChecklistItem;
import docvault.pack.api.ConstantDef;
import docvault.pack.api.DocumentTypeDef;
import docvault.pack.api.ExtractionDef;
import docvault.pack.api.FieldDef;
import docvault.pack.api.Finding;
import docvault.pack.api.Guide;
import docvault.pack.api.Overview;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.OwnEntryDef;
import docvault.pack.api.Pack;
import docvault.pack.api.PackInfo;
import docvault.pack.api.SourceNeed;
import docvault.pack.api.SplitDef;
import docvault.pack.api.YearFacts;
import docvault.pack.api.YearSupport;
import docvault.pack.chzhtax.rules.ChecklistRules;
import docvault.pack.chzhtax.rules.FindingRules;
import docvault.pack.chzhtax.rules.OverviewRules;
import docvault.pack.chzhtax.rules.RuleSets;
import docvault.pack.chzhtax.rules.SalarySum;
import java.util.List;
import java.util.Optional;

/**
 * The pack of docs/spec/07. It knows its years, papers, fields and official sources, how to read a
 * paper, and the lines of the form with their state. It calculates a part of the lines. For the
 * others the guide has only the amounts that the user typed.
 */
public final class ZurichTaxPack implements Pack {

    private static final String ID = "ch-zh-tax";

    private static final String FORM = ID + ".guide.form_300";

    private static final List<String> JURISDICTIONS = List.of("CH", "CH-ZH");

    /** docs/spec/07, section 3.2. */
    private static final int FIRST_YEAR = 2000;

    private static final int LAST_YEAR = 2100;

    /** The release command reads the ID and the version here, so both are plain texts. */
    @Override
    public PackInfo info() {
        return new PackInfo(
                "ch-zh-tax", "2026.26", ID + ".name", "CHF", List.of("de"), JURISDICTIONS);
    }

    @Override
    public List<DocumentTypeDef> documentTypes() {
        return DocumentTypes.ALL;
    }

    @Override
    public List<FieldDef> fields() {
        return Fields.ALL;
    }

    @Override
    public SplitDef split() {
        return SplitInstructions.DEFINITION;
    }

    @Override
    public Optional<ExtractionDef> extraction(String documentTypeId) {
        return ReadingInstructions.of(documentTypeId);
    }

    @Override
    public List<CalculatedValue> calculatedValues(YearFacts facts) {
        return SalarySum.of(facts);
    }

    @Override
    public YearSupport yearSupport(int year) {
        if (RuleSets.exists(year)) {
            return YearSupport.FULL;
        }
        return year >= FIRST_YEAR && year <= LAST_YEAR
                ? YearSupport.ARCHIVE_ONLY
                : YearSupport.NOT_SUPPORTED;
    }

    @Override
    public List<ChecklistItem> checklist(YearFacts current, Optional<YearFacts> previous) {
        return ChecklistRules.items(current, previous, DocumentTypes.ALL, Fields.ALL);
    }

    @Override
    public Overview overview(YearFacts facts) {
        return OverviewRules.of(facts);
    }

    @Override
    public List<Finding> findings(YearFacts current, Optional<YearFacts> previous) {
        return FindingRules.of(current, previous);
    }

    @Override
    public List<OwnEntryDef> ownEntries(int year) {
        return RuleSets.ownEntries(year);
    }

    @Override
    public List<ConstantDef> constants(int year) {
        return RuleSets.constants(year);
    }

    @Override
    public Guide guide(YearFacts facts, List<OwnEntry> entries) {
        return new Guide(FORM, RuleSets.guide(facts, entries));
    }

    @Override
    public List<Attachment> attachments(YearFacts facts, Guide guide) {
        return RuleSets.attachments(facts, guide.sections());
    }

    /**
     * The texts of a frozen copy: the form with its lines, own entries, notes, steps and papers.
     */
    @Override
    public Optional<String> germanText(String key) {
        return key.equals(FORM)
                ? Optional.of("Formular 300")
                : Optional.ofNullable(RuleSets.germanTexts().get(key));
    }

    @Override
    public AgentDef agent(int year) {
        return AnalystInstructions.definition(JURISDICTIONS);
    }

    @Override
    public List<SourceNeed> sources(int year) {
        return yearSupport(year) == YearSupport.NOT_SUPPORTED ? List.of() : Sources.of(year);
    }
}
