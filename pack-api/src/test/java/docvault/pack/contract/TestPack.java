package docvault.pack.contract;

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
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.GuideSection;
import docvault.pack.api.ItemState;
import docvault.pack.api.ListRow;
import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.Overview;
import docvault.pack.api.OverviewSection;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.OwnEntryDef;
import docvault.pack.api.Pack;
import docvault.pack.api.PackInfo;
import docvault.pack.api.SourceNeed;
import docvault.pack.api.SplitDef;
import docvault.pack.api.Step;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import docvault.pack.api.YearSupport;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/** A pack that keeps the contract and answers each question with one object. */
class TestPack implements Pack {

    static final String ID = "TEST-good";

    /** The places of an ID, and of a text key. */
    static final List<String> IDS =
            List.of(
                    "type",
                    "field",
                    "item",
                    "overview",
                    "finding",
                    "entry",
                    "constant",
                    "section",
                    "line",
                    "need",
                    "attachment",
                    "source");

    static final List<String> KEYS =
            List.of(
                    "name",
                    "type_name",
                    "field_name",
                    "value_step",
                    "item_name",
                    "overview_name",
                    "finding_text",
                    "entry_name",
                    "form_name",
                    "section_name",
                    "line_name",
                    "line_step",
                    "line_note",
                    "attachment_name",
                    "row_name",
                    "source_title");

    /** The keys that a frozen copy needs as a German text. */
    static final List<String> LABELS =
            List.of(
                    "entry_name",
                    "form_name",
                    "section_name",
                    "line_name",
                    "line_step",
                    "line_note",
                    "attachment_name",
                    "row_name");

    private static final Money MONEY = new Money(new BigDecimal("0.01"), "CHF");

    private final String foreign;

    TestPack() {
        this("");
    }

    /** The name in this place belongs to another pack. */
    TestPack(String foreign) {
        this.foreign = foreign;
    }

    private String name(String place) {
        return (place.equals(foreign) ? "TEST-other" : ID) + "." + place;
    }

    @Override
    public PackInfo info() {
        return new PackInfo(
                ID, "TEST-1", name("name"), "CHF", List.of("de"), List.of("TEST-place"));
    }

    @Override
    public List<DocumentTypeDef> documentTypes() {
        List<String> fields = List.of(name("field"));
        return List.of(
                new DocumentTypeDef(name("type"), name("type_name"), "TEST-paper", fields, fields));
    }

    @Override
    public List<FieldDef> fields() {
        return List.of(
                new FieldDef(
                        name("field"),
                        name("field_name"),
                        "TEST-field",
                        ValueType.MONEY,
                        true,
                        false));
    }

    @Override
    public SplitDef split() {
        return new SplitDef("TEST-1", "TEST-instructions");
    }

    @Override
    public Optional<ExtractionDef> extraction(String documentTypeId) {
        return Optional.empty();
    }

    @Override
    public List<CalculatedValue> calculatedValues(YearFacts facts) {
        return facts.documents().stream()
                .map(document ->
                        new CalculatedValue(
                                document.documentId(),
                                name("field"),
                                MONEY,
                                List.of(step("value_step"))))
                .toList();
    }

    private Step step(String place) {
        Operand constant =
                new Operand(
                        Optional.empty(),
                        Optional.of(name("constant")),
                        Optional.empty(),
                        Optional.of(MONEY),
                        Optional.empty());
        return new Step(name(place), "SUM", List.of(constant), MONEY);
    }

    @Override
    public YearSupport yearSupport(int year) {
        return switch (year) {
            case 1970 -> YearSupport.FULL;
            case 1971 -> YearSupport.ARCHIVE_ONLY;
            default -> YearSupport.NOT_SUPPORTED;
        };
    }

    @Override
    public List<ChecklistItem> checklist(YearFacts current, Optional<YearFacts> previous) {
        return List.of(
                new ChecklistItem(
                        name("item"),
                        name("item_name"),
                        ItemState.PRESENT,
                        List.of(),
                        previous.isPresent(),
                        Optional.empty(),
                        Optional.empty()));
    }

    @Override
    public Overview overview(YearFacts facts) {
        return new Overview(
                List.of(
                        new OverviewSection(
                                name("overview"),
                                name("overview_name"),
                                Optional.of(MONEY),
                                List.of())),
                0);
    }

    @Override
    public List<Finding> findings(YearFacts current, Optional<YearFacts> previous) {
        return List.of(
                new Finding(
                        name("finding"),
                        "MISSING_PAPER",
                        name("finding_text"),
                        List.of(),
                        List.of()));
    }

    @Override
    public List<OwnEntryDef> ownEntries(int year) {
        return yearSupport(year) == YearSupport.FULL
                ? List.of(new OwnEntryDef(name("entry"), name("entry_name"), true))
                : List.of();
    }

    @Override
    public List<ConstantDef> constants(int year) {
        return List.of(new ConstantDef(name("constant"), name("source"), "TEST-place"));
    }

    @Override
    public Guide guide(YearFacts facts, List<OwnEntry> entries) {
        GuideField line =
                new GuideField(
                        name("line"),
                        name("line_name"),
                        "TEST-line",
                        GuideFieldState.NEEDS_CHECK,
                        entries.getFirst().amount(),
                        Optional.empty(),
                        List.of(step("line_step")),
                        List.of(),
                        List.of(name("need")),
                        Optional.of(name("line_note")));
        return new Guide(
                name("form_name"),
                List.of(
                        new GuideSection(
                                name("section"),
                                name("section_name"),
                                "TEST-section",
                                List.of(line))));
    }

    @Override
    public List<Attachment> attachments(YearFacts facts, Guide guide) {
        ListRow row =
                new ListRow(
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(name("row_name")),
                        Optional.of(MONEY),
                        Optional.empty(),
                        List.of(),
                        false);
        return List.of(
                new Attachment(
                        name("attachment"),
                        name("attachment_name"),
                        List.of(),
                        true,
                        List.of(row)));
    }

    @Override
    public Optional<String> germanText(String key) {
        return Optional.of("TEST-text of " + key);
    }

    @Override
    public AgentDef agent(int year) {
        return new AgentDef("TEST-1", "TEST-instructions", List.of("TEST-place"));
    }

    @Override
    public List<SourceNeed> sources(int year) {
        return List.of(
                new SourceNeed(
                        name("source"),
                        "TEST-office",
                        name("source_title"),
                        "TEST-place",
                        1970,
                        Optional.empty()));
    }
}
