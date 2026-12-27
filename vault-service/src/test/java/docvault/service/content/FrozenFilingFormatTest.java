package docvault.service.content;

import static docvault.service.content.RecordFormatTest.changed;
import static docvault.service.content.RecordFormatTest.frame;
import static docvault.service.content.RecordFormatTest.refusal;
import static docvault.service.content.TestFrozenFiling.CONTENT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.crypto.NotOpened;
import docvault.crypto.PaddingFrame;
import docvault.pack.api.Guide;
import docvault.service.content.ContentRefusedException.Reason;
import docvault.service.period.FrozenFilingContentV1;
import docvault.service.period.FrozenFilingFormat;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The strict reader of a frozen copy (part 02, section 9). */
class FrozenFilingFormatTest {

    private static final FrozenFilingFormat FORMAT = new FrozenFilingFormat();

    private static final String SMALLEST =
            "{\"filingId\":\"00000000-0000-4000-8000-000000000012\","
                    + "\"year\":1970,\"packId\":\"TEST-pack\",\"packVersion\":\"TEST-version\","
                    + "\"sourceVersionIds\":[],\"filedOn\":\"1970-01-01\",\"persons\":[],"
                    + "\"guide\":{\"formNameKey\":\"TEST-form\",\"sections\":[]},\"texts\":{},"
                    + "\"values\":[],\"constants\":[],\"ownEntries\":[],\"attachments\":[],"
                    + "\"lists\":[]}";

    @Test
    void aFieldWithoutAValueIsNotWritten() throws NotOpened {
        FrozenFilingContentV1 content =
                new FrozenFilingContentV1(
                        TestContents.id(12),
                        1970,
                        "TEST-pack",
                        "TEST-version",
                        Optional.empty(),
                        List.of(),
                        LocalDate.EPOCH,
                        Optional.empty(),
                        List.of(),
                        new Guide("TEST-form", List.of()),
                        Map.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of());

        assertEquals(SMALLEST, json(content));
        assertEquals(content, FORMAT.read(1, frame(SMALLEST)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"filingId\":\"00000000-0000-4000-8000-000000000012\",|",
                "\"year\":1970,|",
                "1970,|\"1970\",",
                "\"packVersion\":\"TEST-version\",|",
                "\"TEST-pack\"|null",
                "\"TEST-pack\"|\"TEST-pack\",\"CANARY\":1",
                "\"TEST-pack\"|\"TEST-pack\",\"corpusReleaseId\":null",
                "\"1970-01-01\"|0",
                "\"1970-01-01\"|\"1970-01-01T00:00:00Z\"",
                "\"TEST-form\"|\"\"",
                "\"texts\":{},|",
                "\"texts\":{}|\"texts\":{\"TEST-key\":null}",
                "\"texts\":{}|\"texts\":{\"TEST-key\":1}",
                "\"lists\":[]|\"lists\":[null]"
            })
    void aSmallCopyWithOneWrongFieldIsRefused(String change) {
        assertEquals(Reason.DAMAGED, refusal(FORMAT, 1, frame(changed(SMALLEST, change))));
    }

    /** The parts that only a full copy has. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"role\":\"PRIMARY\"|\"CANARY\":\"PRIMARY\"",
                "\"READY\"|\"CANARY\"",
                "\"number\":\"1.5\"|\"number\":1.5",
                "\"number\":\"1.5\"|\"number\":\"1E+2\"",
                "\"amount\":\"0.01\"|\"amount\":0.01",
                "\"valueSetVersion\":2,|",
                "\"page\":1|\"page\":0",
                "[0,0.25,0.5,1]|[0,0.25,0.5]",
                "[0,0.25,0.5,1]|[0,0.25,0.5,1.01]",
                "[0,0.25,0.5,1]|[-0.01,0.25,0.5,1]",
                "[0,0.25,0.5,1]|[\"0\",0.25,0.5,1]",
                "\"TEST-pack.own.b\"|\"TEST-pack.own.a\"",
                "\"sha256\":\"00|\"sha256\":\"0A",
                "\"sha256\":\"00|\"sha256\":\"",
                "\"rows\":|\"CANARY\":"
            })
    void aFullCopyWithOneWrongFieldIsRefused(String change) throws NotOpened {
        String json = json(CONTENT);

        assertEquals(CONTENT, FORMAT.read(1, frame(json)));
        assertEquals(Reason.DAMAGED, refusal(FORMAT, 1, frame(changed(json, change))));
    }

    @Test
    void theTextOfARecordShowsNoContent() {
        List<Object> contents =
                List.of(
                        CONTENT,
                        CONTENT.persons().getFirst(),
                        CONTENT.values().getFirst(),
                        CONTENT.values().getFirst().place().orElseThrow(),
                        CONTENT.constants().getFirst(),
                        CONTENT.ownEntries().getFirst(),
                        CONTENT.attachments().getFirst(),
                        CONTENT.lists().getFirst(),
                        CONTENT.lists().getFirst().rows().getFirst());

        for (Object content : contents) {
            String text = content.toString();
            assertFalse(text.matches(".*(TEST|1970|PRIMARY|0\\.).*"), text);
        }
    }

    private static String json(FrozenFilingContentV1 content) throws NotOpened {
        return new String(PaddingFrame.unwrap(FORMAT.write(content)), StandardCharsets.UTF_8);
    }
}
