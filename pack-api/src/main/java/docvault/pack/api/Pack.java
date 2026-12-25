package docvault.pack.api;

import java.util.List;
import java.util.Optional;

/**
 * A pack: document types, fields and rules of one subject. The core finds it with ServiceLoader and
 * checks each answer. The same input always gives the same answer.
 */
public interface Pack {

    PackInfo info();

    // Documents and values

    List<DocumentTypeDef> documentTypes();

    List<FieldDef> fields();

    SplitDef split();

    /** Empty for a document type without values to read. */
    Optional<ExtractionDef> extraction(String documentTypeId);

    List<CalculatedValue> calculatedValues(YearFacts facts);

    // Years

    YearSupport yearSupport(int year);

    List<ChecklistItem> checklist(YearFacts current, Optional<YearFacts> previous);

    Overview overview(YearFacts facts);

    List<Finding> findings(YearFacts current, Optional<YearFacts> previous);

    // Return

    /** Each own entry that a return of this year can hold. The core refuses all others. */
    List<OwnEntryDef> ownEntries(int year);

    /** Each constant that a step of this year can name. The core refuses all others. */
    List<ConstantDef> constants(int year);

    Guide guide(YearFacts facts, List<OwnEntry> entries);

    List<Attachment> attachments(YearFacts facts, Guide guide);

    /** The German text of a key, for the frozen copy. It must read the same without this pack. */
    Optional<String> germanText(String key);

    // Analyst

    AgentDef agent(int year);

    List<SourceNeed> sources(int year);

    // Machine-readable statements

    default Optional<StatementImportDef> statementImport() {
        return Optional.empty();
    }
}
