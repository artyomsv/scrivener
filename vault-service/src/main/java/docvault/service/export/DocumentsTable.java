package docvault.service.export;

import docvault.pack.api.ValueState;
import docvault.service.document.AttributeView;
import docvault.service.document.DocumentView;
import docvault.service.document.KeptOriginal.Reason;
import docvault.service.document.UploadId;
import docvault.service.export.CsvCell.EmptyCell;
import docvault.service.export.CsvTable.Column;
import docvault.service.export.CsvTable.Kind;
import docvault.service.export.Inventory.Place;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * One row for each document, with its original and the properties that its user sees (docs/spec/05,
 * section 18.2). A row names a file only when the export has it.
 */
final class DocumentsTable {

    static final String PATH = "data/documents.csv";

    private static final CsvTable TABLE =
            new CsvTable(
                    List.of(
                            new Column("document", Kind.TEXT),
                            new Column("name", Kind.TEXT),
                            new Column("part", Kind.NUMBER),
                            new Column("original", Kind.TEXT),
                            new Column("original_missing", Kind.TEXT),
                            new Column("first_page", Kind.NUMBER),
                            new Column("last_page", Kind.NUMBER),
                            new Column("type", Kind.TEXT),
                            new Column("type_state", Kind.TEXT),
                            new Column("year", Kind.NUMBER),
                            new Column("year_state", Kind.TEXT),
                            new Column("person", Kind.TEXT),
                            new Column("person_state", Kind.TEXT),
                            new Column("person_id", Kind.TEXT),
                            new Column("person_on_paper", Kind.TEXT),
                            new Column("issuer", Kind.TEXT),
                            new Column("issuer_state", Kind.TEXT),
                            new Column("document_date", Kind.TEXT),
                            new Column("document_date_state", Kind.TEXT),
                            new Column("uploaded_utc", Kind.TEXT),
                            new Column("problem", Kind.TEXT)));

    private final Inventory inventory;
    private final Map<UUID, String> persons;
    private final UnaryOperator<String> typeNames;

    /**
     * @param persons the names by ID
     * @param typeNames gives the name of a type for its ID, or the ID when nobody knows it
     */
    DocumentsTable(
            Inventory inventory, Map<UUID, String> persons, UnaryOperator<String> typeNames) {
        this.inventory = inventory;
        this.persons = persons;
        this.typeNames = typeNames;
    }

    ReadyFile of(List<DocumentView> documents) {
        List<byte[]> pieces = new ArrayList<>();
        pieces.add(TABLE.head());
        documents.forEach(document -> pieces.add(TABLE.row(cells(document))));
        return new ReadyFile(PATH, pieces);
    }

    private List<CsvCell> cells(DocumentView document) {
        Optional<UploadId> upload = Optional.ofNullable(document.uploadId()).map(UploadId::new);
        Optional<Place> place = upload.flatMap(inventory::placeOf);
        List<CsvCell> cells = new ArrayList<>();
        cells.add(CsvCell.of(document.id().toString()));
        cells.add(text(document.name()));
        cells.add(number(place.map(Place::part).orElse(null)));
        cells.add(text(place.map(Place::path).orElse(null)));
        cells.add(text(upload.flatMap(inventory::reasonOf).map(Reason::toString).orElse(null)));
        cells.add(number(document.firstPage()));
        cells.add(number(document.lastPage()));
        add(cells, document.type(), type -> CsvCell.of(typeNames.apply(type)));
        add(cells, document.year(), DocumentsTable::number);
        add(cells, document.person(), this::person);
        String known = personIdOf(document.person());
        boolean isNamed = known != null && persons.containsKey(UUID.fromString(known));
        cells.add(text(isNamed ? null : known));
        cells.add(text(document.personText()));
        add(cells, document.issuer(), CsvCell::of);
        add(cells, document.documentDate(), date -> CsvCell.of(date.toString()));
        cells.add(CsvCell.of(document.createdAt().toString()));
        cells.add(text(problemOf(document)));
        return cells;
    }

    /** The value and its state. */
    private static <T> void add(
            List<CsvCell> cells, AttributeView<T> property, Function<T, CsvCell> cell) {
        if (property == null) {
            cells.add(new EmptyCell());
            cells.add(new EmptyCell());
            return;
        }
        cells.add(property.value() == null ? new EmptyCell() : cell.apply(property.value()));
        cells.add(CsvCell.of(stateOf(property)));
    }

    /** The word "differs" wins, because a person has to look at this value again. */
    private static String stateOf(AttributeView<?> property) {
        if (property.differs() != null) {
            return "differs";
        }
        return wordOf(property.state());
    }

    static String wordOf(ValueState state) {
        return switch (state) {
            case CHECKED -> "checked";
            case UNCLEAR -> "unclear";
            case MACHINE, CALCULATED -> "not_checked";
        };
    }

    /** Two persons can have the same name. */
    private static String personIdOf(AttributeView<UUID> person) {
        return person == null || person.value() == null ? null : person.value().toString();
    }

    /** The ID stays when the names of the vault are damaged, so a person sees that one is set. */
    private CsvCell person(UUID id) {
        return CsvCell.of(persons.getOrDefault(id, id.toString()));
    }

    /**
     * Null for a document that opens. Nobody knows its upload without that, so no file is named.
     */
    static String problemOf(DocumentView document) {
        if (document.uploadId() != null) {
            return null;
        }
        boolean isOldKeyMissing = Boolean.TRUE.equals(document.oldKeyMissing());
        return (isOldKeyMissing ? Reason.OLD_KEY_MISSING : Reason.RECORD_CONTENT_DAMAGED)
                .toString();
    }

    private static CsvCell text(String value) {
        return value == null ? new EmptyCell() : CsvCell.of(value);
    }

    private static CsvCell number(Integer value) {
        return value == null ? new EmptyCell() : CsvCell.of(BigDecimal.valueOf(value));
    }
}
