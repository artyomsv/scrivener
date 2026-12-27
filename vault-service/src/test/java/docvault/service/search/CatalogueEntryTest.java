package docvault.service.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import docvault.pack.api.Money;
import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import docvault.service.document.DocumentId;
import docvault.service.document.ReviewState;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.UploadId;
import docvault.service.search.CatalogueEntry.Attribute;
import docvault.service.search.CatalogueEntry.Duplicate;
import docvault.service.search.CatalogueEntry.Value;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** What an entry stores and what it shows when somebody prints it. */
class CatalogueEntryTest {

    private static final UUID DOCUMENT = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID UPLOAD = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final UUID PERSON = UUID.fromString("00000000-0000-4000-8000-000000000003");
    private static final UUID OTHER = UUID.fromString("00000000-0000-4000-8000-000000000004");

    private static final UUID VALUE = UUID.fromString("00000000-0000-4000-8000-000000000005");

    /** Each text that a person or a paper gives has the marker. */
    private static final CatalogueEntry FULL =
            new CatalogueEntry(
                    new DocumentId(DOCUMENT),
                    3,
                    new UploadId(UPLOAD),
                    2,
                    Optional.of(5),
                    Optional.of(1),
                    Optional.of(4),
                    "CANARY-name",
                    Optional.of(
                            new Attribute<>(Optional.of("CANARY-type"), ValueState.MACHINE, false)),
                    Optional.of(new Attribute<>(Optional.empty(), ValueState.CHECKED, true)),
                    Optional.of(new Attribute<>(Optional.of(PERSON), ValueState.UNCLEAR, false)),
                    Optional.of(
                            new Attribute<>(
                                    Optional.of("CANARY-issuer"), ValueState.MACHINE, false)),
                    List.of(
                            new Value(
                                    VALUE,
                                    "CANARY-field",
                                    ValueType.MONEY,
                                    "0.01",
                                    Optional.of(new Money(new BigDecimal("0.01"), "CHF")),
                                    ValueState.CALCULATED,
                                    true,
                                    false,
                                    Optional.of(PERSON),
                                    Optional.of(6))),
                    ReadingState.READ,
                    Optional.of("CANARY-problem"),
                    Optional.of("CANARY-hash"),
                    Instant.EPOCH,
                    Optional.of(
                            new Duplicate(
                                    Duplicate.Kind.SAME_PAPER,
                                    new DocumentId(OTHER),
                                    Optional.of(Duplicate.Decision.DIFFERENT))),
                    Optional.of("CANARY-key"),
                    ReviewState.TO_CHECK);

    private static final String STORED =
            """
            {
              "documentId": {"value": "00000000-0000-4000-8000-000000000001"},
              "documentVersion": 3,
              "uploadId": {"value": "00000000-0000-4000-8000-000000000002"},
              "uploadVersion": 2,
              "valueSetVersion": 5,
              "firstPage": 1,
              "lastPage": 4,
              "name": "CANARY-name",
              "type": {"value": "CANARY-type", "state": "MACHINE", "differs": false},
              "year": {"state": "CHECKED", "differs": true},
              "person": {"value": "00000000-0000-4000-8000-000000000003", "state": "UNCLEAR", "differs": false},
              "issuer": {"value": "CANARY-issuer", "state": "MACHINE", "differs": false},
              "values": [
                {
                  "valueId": "00000000-0000-4000-8000-000000000005",
                  "fieldId": "CANARY-field",
                  "type": "MONEY",
                  "text": "0.01",
                  "money": {"amount": 0.01, "currency": "CHF"},
                  "state": "CALCULATED",
                  "dismissed": true,
                  "differs": false,
                  "personId": "00000000-0000-4000-8000-000000000003",
                  "row": 6
                }
              ],
              "readingState": "READ",
              "problem": "CANARY-problem",
              "sha256": "CANARY-hash",
              "uploadedAt": "1970-01-01T00:00:00Z",
              "duplicate": {
                "kind": "SAME_PAPER",
                "otherDocumentId": {"value": "00000000-0000-4000-8000-000000000004"},
                "decision": "DIFFERENT"
              },
              "compareText": "CANARY-key",
              "reviewState": "TO_CHECK"
            }
            """;

    /** A stored index is read with this form. A change needs a new number of the index. */
    @Test
    void theStoredFormHoldsEachField() throws JsonProcessingException {
        ObjectMapper json = new ObjectMapper();

        assertEquals(json.readTree(STORED), json.readTree(CatalogueJson.write(FULL)));
    }

    /** Else the text would stop the whole year later (docs/spec/05, section 12.1). */
    @Test
    void onlyAnUnclearValueCanHaveNoText() {
        assertEquals("", valueWithoutText(ValueState.UNCLEAR).text());
        for (ValueState state :
                List.of(ValueState.MACHINE, ValueState.CALCULATED, ValueState.CHECKED)) {
            assertThrows(IllegalArgumentException.class, () -> valueWithoutText(state));
        }
    }

    /** A pack refuses an empty text, and one paper would stop the whole year. */
    @Test
    void aPropertyOrAFieldIsNeverAnEmptyText() {
        for (String empty : List.of("", " ")) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new Attribute<>(Optional.of(empty), ValueState.UNCLEAR, false));
            assertThrows(IllegalArgumentException.class, () -> value(empty, ValueState.UNCLEAR));
        }
    }

    private static Value valueWithoutText(ValueState state) {
        return value("TEST-field", state);
    }

    private static Value value(String fieldId, ValueState state) {
        return new Value(
                VALUE,
                fieldId,
                ValueType.TEXT,
                "",
                Optional.empty(),
                state,
                false,
                false,
                Optional.empty(),
                Optional.empty());
    }

    /** One of the records of T-ARC-13. The rule there reads the code, and this test the text. */
    @Test
    void aPrintedEntryShowsOnlyIdsAndSizes() {
        assertEquals("CatalogueEntry[" + DOCUMENT + ", version 3, values 1]", FULL.toString());
        assertEquals("Attribute[]", FULL.issuer().orElseThrow().toString());
        assertEquals("Value[]", FULL.values().getFirst().toString());
        assertEquals("Duplicate[" + OTHER + "]", FULL.duplicate().orElseThrow().toString());
        assertEquals(
                "PageEntry[" + UPLOAD + ", 11 characters]",
                TestIndexes.page(FULL, 1, "CANARY-page").toString());
    }
}
