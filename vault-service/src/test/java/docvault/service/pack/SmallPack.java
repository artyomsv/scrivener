package docvault.service.pack;

import docvault.pack.api.AgentDef;
import docvault.pack.api.Attachment;
import docvault.pack.api.CalculatedValue;
import docvault.pack.api.ChecklistItem;
import docvault.pack.api.ConstantDef;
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
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import docvault.pack.api.YearSupport;
import java.util.List;
import java.util.Optional;

/** A pack that knows only its types and fields. Without parameters it is the second test pack. */
public class SmallPack implements Pack {

    static final String OTHER = "TEST-other";

    private final String id;
    private final List<DocumentTypeDef> types;
    private final List<FieldDef> fields;

    /** ServiceLoader uses it. */
    public SmallPack() {
        this(OTHER, List.of(type(OTHER + ".letter")), List.of(field(OTHER + ".amount")));
    }

    SmallPack(String id, List<DocumentTypeDef> types, List<FieldDef> fields) {
        this.id = id;
        this.types = List.copyOf(types);
        this.fields = List.copyOf(fields);
    }

    static DocumentTypeDef type(String id, String... fieldIds) {
        return new DocumentTypeDef(id, id, "TEST-paper", List.of(fieldIds), List.of());
    }

    static FieldDef field(String id) {
        return new FieldDef(id, id, "TEST-field", ValueType.MONEY, true, false);
    }

    @Override
    public PackInfo info() {
        return new PackInfo(
                id, "TEST-1", id + ".name", "CHF", List.of("de"), List.of("TEST-place"));
    }

    @Override
    public List<DocumentTypeDef> documentTypes() {
        return types;
    }

    @Override
    public List<FieldDef> fields() {
        return fields;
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
        return List.of();
    }

    @Override
    public YearSupport yearSupport(int year) {
        return YearSupport.ARCHIVE_ONLY;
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

    @Override
    public List<ConstantDef> constants(int year) {
        return List.of();
    }

    @Override
    public List<ConstantDef> constants(int year) {
        return List.of();
    }

    @Override
    public Guide guide(YearFacts facts, List<OwnEntry> entries) {
        return new Guide(id + ".guide", List.of());
    }

    @Override
    public List<Attachment> attachments(YearFacts facts, Guide guide) {
        return List.of();
    }

    @Override
    public Optional<String> germanText(String key) {
        return Optional.empty();
    }

    /** It has no year with a return, so nobody asks for a text. */
    @Override
    public Optional<String> germanText(String key) {
        return Optional.empty();
    }

    @Override
    public AgentDef agent(int year) {
        return new AgentDef("TEST-1", "TEST-instructions", List.of("TEST-place"));
    }

    @Override
    public List<SourceNeed> sources(int year) {
        return List.of();
    }
}
