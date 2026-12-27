package docvault.service.content;

import static docvault.service.content.RecordFormatTest.changed;
import static docvault.service.content.RecordFormatTest.frame;
import static docvault.service.content.RecordFormatTest.refusal;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.crypto.NotOpened;
import docvault.crypto.PaddingFrame;
import docvault.service.content.ContentRefusedException.Reason;
import docvault.service.document.ValueSetContentV1;
import docvault.service.document.ValueSetContentV1.Value;
import docvault.service.document.ValueSetFormat;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The strict reader of the values of a document (part 02, section 9). */
class ValueSetContentTest {

    private static final String ID = "00000000-0000-4000-8000-000000000005";

    private static final String VALUE =
            "{\"valueId\":\""
                    + ID
                    + "\",\"fieldId\":\"TEST-field\",\"type\":\"MONEY\",\"text\":\"0.01\","
                    + "\"money\":{\"amount\":\"0.01\",\"currency\":\"CHF\"},"
                    + "\"state\":\"MACHINE\",\"origin\":\"EXTRACT\",\"confidence\":100,"
                    + "\"corrected\":false,\"dismissed\":false}";

    private static final String VALUES =
            "{\"documentId\":\"00000000-0000-4000-8000-000000000009\",\"packId\":\"TEST-pack\","
                    + "\"packVersion\":\"TEST-version\",\"values\":["
                    + VALUE
                    + "]}";

    @Test
    void theFormHasOnlyTheFieldsWithAValue() throws NotOpened {
        ValueSetFormat format = new ValueSetFormat();
        ValueSetContentV1 content = format.read(1, frame(VALUES));

        assertEquals(1, content.values().size());
        assertEquals(
                VALUES,
                new String(PaddingFrame.unwrap(format.write(content)), StandardCharsets.UTF_8));
    }

    /** A document can lose its last value, and then it has an empty list. */
    @Test
    void aSetCanBeEmpty() {
        String json = VALUES.replace(VALUE, "");

        assertEquals(List.of(), new ValueSetFormat().read(1, frame(json)).values());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"documentId\":\"00000000-0000-4000-8000-000000000009\",|",
                "\"packId\":\"TEST-pack\",|",
                "\"TEST-version\"|null",
                "\"values\":|\"CANARY\":1,\"values\":",
                "\"fieldId\":\"TEST-field\",|",
                "\"text\":\"0.01\",|",
                "\"text\":\"0.01\"|\"text\":0.01",
                "\"amount\":\"0.01\"|\"amount\":0.01",
                "\"MONEY\"|\"CANARY\"",
                "\"MACHINE\"|\"CANARY\"",
                "\"EXTRACT\"|\"CANARY\"",
                "100|101",
                "100|-1",
                "100|\"100\"",
                "\"corrected\":false,|",
                ",\"dismissed\":false|",
                "false}|false,\"row\":\"1\"}",
                "false}|false,\"place\":{\"page\":0,\"box\":[0,0,1,1]}}",
                "false}|false,\"differs\":{\"text\":\"0.02\"}}"
            })
    void aContentWithOneWrongFieldIsRefused(String change) {
        String json = changed(VALUES, change);

        assertEquals(Reason.DAMAGED, refusal(new ValueSetFormat(), 1, frame(json)));
    }

    /** The marks of a value fit together (part 05, section 9.1). */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"MONEY\"|\"TEXT\"",
                "\"MACHINE\"|\"CHECKED\"",
                "false}|false,\"steps\":[]}",
                "false}|false,\"checkedAt\":\"1970-01-01T00:00:00Z\",\"checkedBy\":\"TEST-sub\"}",
                "false}|false,\"checkedBy\":\"TEST-sub\"}"
            })
    void aValueWithAMarkOfAnotherStateIsRefused(String change) {
        String json = changed(VALUES, change);

        assertEquals(Reason.DAMAGED, refusal(new ValueSetFormat(), 1, frame(json)));
    }

    /** Else a change of one value would change two. */
    @Test
    void twoValuesNeverHaveOneId() {
        String second = VALUE.replace("TEST-field", "TEST-other");
        String json = VALUES.replace(VALUE, VALUE + "," + second);
        String right =
                VALUES.replace(VALUE, VALUE + "," + second.replace(ID, ID.replace("5", "6")));

        assertEquals(2, new ValueSetFormat().read(1, frame(right)).values().size());
        assertEquals(Reason.DAMAGED, refusal(new ValueSetFormat(), 1, frame(json)));
    }

    @Test
    void theTextOfTheRecordsShowsNoContent() {
        List<Object> records = new ArrayList<>(List.of(TestValueSet.CONTENT));
        for (Value value : TestValueSet.CONTENT.values()) {
            records.add(value);
            value.machine().ifPresent(records::add);
            value.differs().ifPresent(records::add);
        }

        assertEquals(6, records.size());
        for (Object content : records) {
            String text = content.toString();
            assertFalse(text.contains("TEST") || text.contains("0.0"), text);
        }
    }
}
