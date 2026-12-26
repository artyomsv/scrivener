package docvault.service.content;

import static docvault.service.content.RecordFormatTest.changed;
import static docvault.service.content.RecordFormatTest.frame;
import static docvault.service.content.RecordFormatTest.refusal;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.service.content.ContentRefusedException.Reason;
import docvault.service.search.IndexSnapshotContentV1;
import docvault.service.search.IndexSnapshotContentV1.IndexFile;
import docvault.service.search.IndexSnapshotFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The strict reader of the list of the saved index files (part 02, section 9). */
class IndexSnapshotContentTest {

    private static final String SNAPSHOT =
            "{\"indexVersion\":\"2\",\"files\":[{\"name\":\"TEST-file\","
                    + "\"objectId\":\"00000000-0000-4000-8000-000000000006\",\"bytes\":1,"
                    + "\"sha256\":\"TEST-hash\"}],\"recordVersions\":\"TEST-versions\"}";

    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"indexVersion\":\"2\",|",
                "\"2\"|2",
                "\"2\"|null",
                "\"2\"|\"2\",\"CANARY\":1",
                "\"name\":\"TEST-file\",|",
                "\"bytes\":1,|",
                "\"bytes\":1|\"bytes\":\"1\"",
                "00000000-0000-4000-8000-000000000006|CANARY",
                ",\"sha256\":\"TEST-hash\"|",
                ",\"recordVersions\":\"TEST-versions\"|"
            })
    void aContentWithOneWrongFieldIsRefused(String change) {
        String json = changed(SNAPSHOT, change);

        assertEquals("2", new IndexSnapshotFormat().read(1, frame(SNAPSHOT)).indexVersion());
        assertEquals(Reason.DAMAGED, refusal(new IndexSnapshotFormat(), 1, frame(json)));
    }

    @Test
    void theTextOfTheRecordsShowsNoContent() {
        IndexFile file = new IndexFile("CANARY", TestContents.id(6), 1, "CANARY");
        IndexSnapshotContentV1 content =
                new IndexSnapshotContentV1("CANARY", List.of(file), "CANARY");

        assertFalse(file.toString().contains("CANARY"));
        assertFalse(content.toString().contains("CANARY"));
    }
}
