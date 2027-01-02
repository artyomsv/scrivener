package docvault.service.export;

import docvault.service.document.DocumentView;
import docvault.service.export.CsvCell.EmptyCell;
import docvault.service.export.CsvTable.Column;
import docvault.service.export.CsvTable.Kind;
import docvault.service.export.VaultFile.Copy;
import docvault.service.export.VaultFile.KeyEntry;
import docvault.service.export.VaultFile.NewerValue;
import docvault.service.export.VaultFile.NotNeeded;
import docvault.service.export.VaultFile.PersonEntry;
import docvault.service.export.VaultFile.SamePaper;
import docvault.service.export.VaultFile.VaultEntry;
import docvault.service.export.VaultFile.YearEntry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The same as data/vault.json for a person without a program: one row for each fact, with words in
 * both languages (docs/spec/05, section 18.2).
 */
final class VaultTable {

    static final String PATH = "data/vault.csv";

    private static final CsvTable TABLE =
            new CsvTable(
                    List.of(
                            new Column("text_de", Kind.TEXT),
                            new Column("text_en", Kind.TEXT),
                            new Column("name", Kind.TEXT),
                            new Column("value", Kind.TEXT),
                            new Column("time_utc", Kind.TEXT),
                            new Column("record", Kind.TEXT),
                            new Column("value_id", Kind.TEXT),
                            new Column("problem", Kind.TEXT)));

    private final List<byte[]> rows = new ArrayList<>();
    private final Map<UUID, String> documents = new HashMap<>();

    private VaultTable(List<DocumentView> documents) {
        rows.add(TABLE.head());
        documents.stream()
                .filter(document -> document.name() != null)
                .forEach(document -> this.documents.put(document.id(), document.name()));
    }

    /**
     * @param documents give the names for their IDs
     */
    static ReadyFile of(VaultFile file, List<DocumentView> documents) {
        VaultTable table = new VaultTable(documents);
        table.add(file.vault());
        file.persons().forEach(table::add);
        file.years().forEach(table::add);
        file.keys().forEach(table::add);
        file.newerValues().forEach(table::add);
        file.samePapers().forEach(table::add);
        return new ReadyFile(PATH, table.rows);
    }

    private void add(VaultEntry vault) {
        if (vault.problem() != null) {
            addUnopened(VaultWords.VAULT, vault.id(), vault.problem());
            return;
        }
        add(VaultWords.VAULT_NAME, null, vault.name(), null, vault.id());
        add(VaultWords.VAULT_PLACE, null, vault.place(), null, vault.id());
    }

    private void add(PersonEntry person) {
        if (person.problem() != null) {
            addUnopened(VaultWords.PERSON, person.id(), person.problem());
            return;
        }
        add(VaultWords.of(person.role()), person.name(), null, null, person.id());
        if (person.birthYear() != null) {
            String year = person.birthYear().toString();
            add(VaultWords.BIRTH_YEAR, person.name(), year, null, person.id());
        }
    }

    private void add(YearEntry year) {
        if (year.problem() != null) {
            addUnopened(VaultWords.YEAR, year.id(), year.problem());
            return;
        }
        String number = year.year().toString();
        add(VaultWords.YEAR, null, number, null, year.id());
        for (NotNeeded mark : year.notNeeded()) {
            add(VaultWords.NOT_NEEDED, number, mark.item(), mark.markedAt(), year.id());
        }
    }

    /** The kind and the time are known also when the name does not open. */
    private void add(KeyEntry key) {
        rows.add(
                TABLE.row(
                        cells(
                                VaultWords.of(key.kind(), key.state()),
                                key.name(),
                                key.number() == null ? null : key.number().toString(),
                                key.createdAt(),
                                key.id(),
                                null,
                                key.problem())));
    }

    private void add(NewerValue value) {
        UUID document = value.document();
        VaultWords words = VaultWords.ofNewer(value.property());
        String name = documents.get(document);
        addNamed(words, name, value.value(), null, document, value.valueId());
    }

    private void add(SamePaper paper) {
        UUID first = paper.document();
        for (Copy copy : paper.copies()) {
            addNamed(
                    VaultWords.of(copy.decision()),
                    documents.get(copy.document()),
                    documents.getOrDefault(first, first.toString()),
                    copy.decidedAt(),
                    copy.document(),
                    copy.document().toString());
        }
    }

    private void add(VaultWords words, String name, String value, Instant time, UUID record) {
        addNamed(words, name, value, time, record, null);
    }

    /**
     * @param valueId of the document, the person or the type whose name is the value. Two of them
     *     can have the same name
     */
    private void addNamed(
            VaultWords words,
            String name,
            String value,
            Instant time,
            UUID record,
            String valueId) {
        rows.add(TABLE.row(cells(words, name, value, time, record, valueId, null)));
    }

    private void addUnopened(VaultWords words, UUID record, String problem) {
        rows.add(TABLE.row(cells(words, null, null, null, record, null, problem)));
    }

    private static List<CsvCell> cells(
            VaultWords words,
            String name,
            String value,
            Instant time,
            UUID record,
            String valueId,
            String problem) {
        return List.of(
                CsvCell.of(words.german()),
                CsvCell.of(words.english()),
                text(name),
                text(value),
                text(time == null ? null : time.toString()),
                CsvCell.of(record.toString()),
                text(valueId),
                text(problem));
    }

    private static CsvCell text(String value) {
        return value == null ? new EmptyCell() : CsvCell.of(value);
    }
}
