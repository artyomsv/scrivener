package docvault.service.content;

import static docvault.service.content.RecordFormatTest.changed;
import static docvault.service.content.RecordFormatTest.frame;
import static docvault.service.content.RecordFormatTest.refusal;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.crypto.NotOpened;
import docvault.crypto.PaddingFrame;
import docvault.pack.api.ValueState;
import docvault.service.content.ContentRefusedException.Reason;
import docvault.service.document.DocumentContentV1;
import docvault.service.document.DocumentContentV1.Attribute;
import docvault.service.document.DocumentContentV1.Difference;
import docvault.service.document.DocumentContentV1.Duplicate;
import docvault.service.document.DocumentFormat;
import docvault.service.document.Place;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The strict reader of the content of a document (part 02, section 9). */
class DocumentContentTest {

    private static final String DOCUMENT =
            "{\"uploadId\":\"00000000-0000-4000-8000-000000000012\","
                    + "\"name\":\"TEST-a\",\"namedByPerson\":false,\"year\":{\"value\":1970,"
                    + "\"state\":\"MACHINE\",\"place\":{\"page\":1,\"box\":[0,0.5,1,1]}},"
                    + "\"documentDate\":{\"value\":\"1970-01-01\",\"state\":\"UNCLEAR\"}}";

    @Test
    void theFormHasOnlyTheFieldsWithAValue() throws NotOpened {
        DocumentFormat format = new DocumentFormat();
        DocumentContentV1 content = format.read(1, frame(DOCUMENT));

        assertEquals(Optional.of(1970), content.year().orElseThrow().value());
        assertEquals(Optional.empty(), content.type());
        assertEquals(
                DOCUMENT,
                new String(PaddingFrame.unwrap(format.write(content)), StandardCharsets.UTF_8));
    }

    /** The reading found nothing, or a person said that there is none (part 05, section 8.3). */
    @ParameterizedTest
    @ValueSource(strings = {"UNCLEAR", "CHECKED"})
    void aPropertyCanHaveNoValue(String state) {
        String change = "\"value\":1970,\"state\":\"MACHINE\"|\"state\":\"%s\"".formatted(state);
        String json = changed(DOCUMENT, change);

        Attribute<Integer> year = new DocumentFormat().read(1, frame(json)).year().orElseThrow();

        assertEquals(Optional.empty(), year.value());
        assertEquals(ValueState.valueOf(state), year.state());
    }

    /** Also the types inside of an attribute are strict, and a place is on its page. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"name\":\"TEST-a\",|",
                "\"uploadId\":\"00000000-0000-4000-8000-000000000012\",|",
                "\"namedByPerson\":false,|",
                "false|\"false\"",
                "false|null",
                "false|false,\"CANARY\":1",
                "false|false,\"type\":null",
                "false|false,\"type\":{}",
                "false|false,\"type\":{\"value\":1,\"state\":\"CHECKED\"}",
                "false|false,\"person\":{\"value\":\"CANARY\",\"state\":\"CHECKED\"}",
                "false|false,\"issuer\":{\"state\":\"CHECKED\",\"differs\":{}}",
                "false|false,\"duplicate\":{\"kind\":\"SAME_FILE\"}",
                "1970,|\"1970\",",
                "1970,|1970.0,",
                "1970,|null,",
                "MACHINE|CALCULATED",
                "MACHINE|CANARY",
                "\"page\":1|\"page\":0",
                "0.5,|",
                "0.5|1.5",
                "0.5|-0.5",
                "0.5|\"0.5\"",
                "1970-01-01|1970-01-01T00:00:00Z",
                "1970-01-01|1970-02-30"
            })
    void aContentWithOneWrongFieldIsRefused(String change) {
        String json = changed(DOCUMENT, change);

        assertEquals(Reason.DAMAGED, refusal(new DocumentFormat(), 1, frame(json)));
    }

    @Test
    void theTextOfTheRecordsShowsNoContent() {
        BigDecimal edge = BigDecimal.ONE;
        Place place = new Place(1970, List.of(edge, edge, edge, edge));
        Difference<String> differs = new Difference<>("CANARY", Optional.of(place));
        Attribute<String> attribute =
                new Attribute<>(
                        Optional.of("CANARY"),
                        ValueState.CHECKED,
                        Optional.of(place),
                        Optional.of(differs));
        Duplicate duplicate =
                new Duplicate(
                        Duplicate.Kind.SAME_FILE,
                        TestContents.id(1970),
                        Optional.empty(),
                        Optional.empty());

        for (Object content :
                List.of(place, differs, attribute, duplicate, TestContents.DOCUMENT)) {
            String text = content.toString();
            assertFalse(
                    text.contains("CANARY") || text.contains("1970") || text.contains("TEST"),
                    text);
        }
    }
}
