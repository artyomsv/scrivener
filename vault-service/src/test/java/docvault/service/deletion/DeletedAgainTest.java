package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.Orphans;
import docvault.service.document.TestUploads;
import docvault.service.document.TestUploads.Rows;
import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * An older backup brings an upload back with all documents that it had (docs/spec/02, section
 * 14.3). The one entry of the upload in the delete list takes all of them away again, also a
 * document that went before its upload. No document ever changes its upload, so the backup has it
 * below the same one. The command that reads the list after a restore is not built yet, so this
 * does what it will do: it deletes each target of the list by its ID.
 */
@Covers({"FR-10", "NFR-54", "NFR-55"})
class DeletedAgainTest {

    private final TestDeletions test = new TestDeletions();
    private final String user = test.users.add();

    @AfterEach
    void close() {
        test.close();
    }

    /**
     * @param order the entries that the command does, one after the other. Without the one of the
     *     document, for a gap in the list
     */
    @ParameterizedTest
    @ValueSource(strings = {"UPLOAD", "UPLOAD DOCUMENT", "DOCUMENT UPLOAD"})
    void theEntryOfAnUploadTakesEachOfItsDocuments(String order) throws Exception {
        Rows upload = test.upload(user, 3);
        TestUploads.addValues(test.users, user, upload, 1);
        Rows stays = test.upload(user, 1);
        UUID document = upload.documents().getFirst().value();
        Map<String, UUID> gone = Map.of("DOCUMENT", document, "UPLOAD", upload.upload().value());

        test.deleteNow(user, DeletionTarget.DOCUMENT, document);
        test.run().round();
        test.deleteNow(user, DeletionTarget.UPLOAD, upload.upload().value());
        test.run().round();

        assertEquals("1 1 4 1 0", test.counts(user));
        assertEquals(
                Set.of("DOCUMENT " + document, "UPLOAD " + upload.upload().value()), entries());

        restore(upload);
        assertEquals("2 4 15 2 0", test.counts(user));
        for (String target : List.of(order.split(" "))) {
            test.plan(user, DeletionTarget.valueOf(target), gone.get(target));
            test.run().round();
        }

        assertEquals("1 1 4 1 0", test.counts(user));
        assertEquals(Set.of(stays.name()), test.store.files.keySet());
        assertEquals(
                List.of(), Orphans.in(sql -> test.users.asUser(user, tx -> Orphans.ask(tx, sql))));
    }

    /** The backup is from before both deletions, so it has no task of them. */
    private void restore(Rows upload) {
        test.users.asUser(user, tx -> tx.update("DELETE FROM vault.deletion_task", row -> {}));
        TestUploads.addAgain(test.users, user, upload);
        TestUploads.addValues(test.users, user, upload, 1);
        test.store.files.put(upload.name(), new byte[1]);
    }

    private Set<String> entries() {
        return test.list.entries.values().stream()
                .map(JsonObject::new)
                .map(entry -> entry.getString("targetType") + " " + entry.getString("targetId"))
                .collect(Collectors.toSet());
    }
}
