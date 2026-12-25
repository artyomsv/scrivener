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
import java.util.List;
import java.util.Optional;

/**
 * The pack of docs/spec/07. It knows its years, papers, fields and official sources. It cannot read
 * a paper or calculate yet: these lists are empty, and its two instructions say that there is
 * nothing to do.
 */
public final class ZurichTaxPack implements Pack {

    private static final String ID = "ch-zh-tax";

    private static final String FORM = ID + ".guide.form_300";

    private static final List<String> JURISDICTIONS = List.of("CH", "CH-ZH");

    /** The version of instructions without content. The first real one is another number. */
    private static final String NO_INSTRUCTIONS = "0";

    /** docs/spec/07, section 3.2. */
    private static final int FIRST_YEAR = 2000;

    private static final int LAST_YEAR = 2100;

    /** The only year with a rule set. */
    private static final int FULL_YEAR = 2026;

    /** The release command reads the ID and the version here, so both are plain texts. */
    @Override
    public PackInfo info() {
        return new PackInfo(
                "ch-zh-tax", "2026.0", ID + ".name", "CHF", List.of("de"), JURISDICTIONS);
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
        return new SplitDef(NO_INSTRUCTIONS, "There are no rules yet. Do not split the file.");
    }

    @Override
    public Optional<ExtractionDef> extraction(String documentTypeId) {
        return Optional.empty();
    }

    @Override
    public List<CalculatedValue> calculatedValues(YearFacts facts) {
        return List.of();
    }

    @Override
    public YearSupport yearSupport(int year) {
        if (year == FULL_YEAR) {
            return YearSupport.FULL;
        }
        return year >= FIRST_YEAR && year <= LAST_YEAR
                ? YearSupport.ARCHIVE_ONLY
                : YearSupport.NOT_SUPPORTED;
    }

    @Override
    public List<ChecklistItem> checklist(YearFacts current, Optional<YearFacts> previous) {
        return List.of();
    }

    @Override
    public Overview overview(YearFacts facts) {
        return new Overview(List.of(), 0);
    }

    @Override
    public List<Finding> findings(YearFacts current, Optional<YearFacts> previous) {
        return List.of();
    }

    @Override
    public List<OwnEntryDef> ownEntries(int year) {
        return List.of();
    }

    /** The rule set of the year brings them. */
    @Override
    public List<ConstantDef> constants(int year) {
        return List.of();
    }

    @Override
    public Guide guide(YearFacts facts, List<OwnEntry> entries) {
        return new Guide(FORM, List.of());
    }

    @Override
    public List<Attachment> attachments(YearFacts facts, Guide guide) {
        return List.of();
    }

    /** The guide has no line yet, so the name of the form is the only text of a frozen copy. */
    @Override
    public Optional<String> germanText(String key) {
        return key.equals(FORM) ? Optional.of("Formular 300") : Optional.empty();
    }

    @Override
    public AgentDef agent(int year) {
        return new AgentDef(
                NO_INSTRUCTIONS, "Answer each question with: I do not know.", JURISDICTIONS);
    }

    @Override
    public List<SourceNeed> sources(int year) {
        return yearSupport(year) == YearSupport.NOT_SUPPORTED ? List.of() : Sources.of(year);
    }
}
