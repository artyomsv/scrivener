package docvault.service.document;

import static docvault.service.document.DocumentDeletionTest.assertGone;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.Tx;
import docvault.service.document.DocumentContentV1.Duplicate;
import docvault.service.document.DocumentContentV1.Duplicate.Decision;
import docvault.service.document.DocumentContentV1.Duplicate.Kind;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.dao.DocumentDao;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.TestUnlock;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ChangesCall;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The marks in the real records, when a person deletes their first paper. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-10", "FR-26", "FR-27"})
class CopyMarksTest {

    private static final String KEYS =
            "SELECT string_agg(version::text, ' ') FROM vault.data_key WHERE record_id = ?::uuid";

    private static final String MOVED = "SELECT count(*) FROM vault.document WHERE version = 2";

    private static TestUsers users;

    @Inject OpenVaults vaults;
    @Inject LockedRecords records;
    @Inject DocumentDao documents;

    private String sub;
    private UploadCall browser;

    /** Trial, never merge. */
    private int partFault = 1;

    /** Trial, never merge: the same test with the fault in the writing. */
    @Test
    void theCopiesOfEachWrittenPartMove() throws Exception {
        partFault = 2;
        theCopiesOfEachPartMove();
    }

    @BeforeAll
    static void connectToTheDatabase() {
        users = new TestUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void openTheVault() throws Exception {
        sub = users.add();
        browser = new UploadCall(TestUnlock.openNew(users, sub));
    }

    @AfterEach
    void closeTheVaults() {
        CopyMarks.partFault = 0;
        TestPlaces.free(vaults);
    }

    /** Trial, never merge: the message has the times. */
    @Test
    void measure() throws Exception {
        List<String> small = new java.util.ArrayList<>();
        for (int number = 0; number < 12; number++) {
            small.add(UploadRows.documentOf(users, sub, browser.stored()));
        }
        StringBuilder times = new StringBuilder();
        int made = 0;
        for (int wanted : List.of(0, 1_000, 4_900)) {
            String first = small.removeFirst();
            int from = made;
            users.asUser(
                    sub,
                    tx -> {
                        for (int number = from; number < wanted; number++) {
                            String paper = number % 100 == 0 ? first : UUID.randomUUID().toString();
                            UploadRows.addDocument(
                                    tx,
                                    UploadRows.add(tx, ReadingState.READ),
                                    Optional.of(sameFileAs(paper)));
                        }
                        return wanted;
                    });
            made = wanted;
            for (int round = 0; round < 3; round++) {
                times.append(timeOf(wanted + " documents", small.removeFirst()));
            }
            times.append(timeOf(wanted + " documents, with copies", first));
        }
        assertEquals("", times.toString());
    }

    private String timeOf(String name, String document) throws Exception {
        long start = System.nanoTime();
        assertGone(browser.deleteDocument(document, 1, true));
        return name + ": " + (System.nanoTime() - start) / 1_000_000 + " ms; ";
    }

    @Test
    void aReadCopyTakesThePlaceAndTheOthersNameIt() throws Exception {
        String upload = browser.stored();
        String first = UploadRows.documentOf(users, sub, upload);
        String older = copyOf(first, ReadingState.STORED);
        String read = copyOf(first, ReadingState.READ);
        String alone = copyOf(UUID.randomUUID().toString(), ReadingState.READ);
        ChangesCall poll = ChangesCall.startedBy(browser.browser());

        assertGone(browser.deleteDocument(first, 1, true));

        assertEquals("", markOf(read));
        assertEquals("SAME_FILE " + read, markOf(older));
        assertEquals("2", text(KEYS, read));
        assertEquals("2", text(KEYS, older));
        assertEquals("1", text(KEYS, alone));
        assertEquals(
                Stream.of(
                                "document " + first + " 1",
                                "document " + older + " 2",
                                "document " + read + " 2",
                                "upload " + upload + " 2")
                        .sorted()
                        .toList(),
                poll.nextItems().stream().sorted().toList());
    }

    /**
     * The other document of the same upload goes too, so it can not take the place. A blocked
     * upload never counts, also when it is the oldest.
     */
    @Test
    void anUploadLeavesNoMarkToOneOfItsDocuments() throws Exception {
        String upload = browser.stored();
        String first = UploadRows.documentOf(users, sub, upload);
        String second = addDocument(new UploadId(UUID.fromString(upload)), first);
        String blocked = copyOf(second, ReadingState.BLOCKED);
        String copy = copyOf(second, ReadingState.STORED);

        assertGone(browser.deleteUpload(upload, 2, 2));

        assertEquals("", markOf(copy));
        assertEquals("SAME_FILE " + copy, markOf(blocked));
    }

    /** The service asks for the documents in parts. */
    @Test
    void theCopiesOfEachPartMove() throws Exception {
        String first = UploadRows.documentOf(users, sub, browser.stored());
        UploadId upload = new UploadId(UUID.fromString(browser.stored()));
        int copies = CopyMarks.PART + 1;
        CopyMarks.partFault = partFault;
        users.asUser(
                sub,
                tx -> {
                    for (int number = 0; number < copies; number++) {
                        UploadRows.addDocument(tx, upload, Optional.of(sameFileAs(first)));
                    }
                    return copies;
                });

        assertGone(browser.deleteDocument(first, 1, true));

        int moved = users.asUser(sub, CopyMarksTest::moved);
        assertEquals(copies, moved);
    }

    /** One without its key, one with other bytes, and one that a newer version wrote. */
    @Test
    void aDocumentThatDoesNotOpenStopsNoDeletion() throws Exception {
        String upload = browser.stored();
        String first = UploadRows.documentOf(users, sub, upload);
        String copy = copyOf(first, ReadingState.READ);
        String withoutKey = copyOf(first, ReadingState.READ);
        change("DELETE FROM vault.data_key WHERE record_id = ?::uuid", withoutKey);
        for (String content : List.of("'\\x01'", "set_byte(locked_content, 0, 2)")) {
            change(
                    "UPDATE vault.document SET locked_content = " + content + " WHERE id = ?::uuid",
                    copyOf(first, ReadingState.READ));
        }

        List<JsonObject> lines =
                LogLines.ofRequests(() -> assertGone(delete(first))).stream()
                        .filter(line -> "document_marks_not_read".equals(line.getString("event")))
                        .toList();

        assertEquals("", markOf(copy));
        assertEquals(1, lines.size());
        assertEquals("WARN", lines.getFirst().getString("level"));
        assertEquals(3, lines.getFirst().getInteger("count"));
    }

    private HttpResponse<String> delete(String document) {
        try {
            return browser.deleteDocument(document, 1, true);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** A document in an upload of its own. The user said that it is the same paper. */
    private String copyOf(String first, ReadingState state) {
        UploadId upload = users.asUser(sub, tx -> UploadRows.add(tx, state));
        return addDocument(upload, first);
    }

    private String addDocument(UploadId upload, String first) {
        return users.asUser(
                        sub,
                        tx -> UploadRows.addDocument(tx, upload, Optional.of(sameFileAs(first))))
                .toString();
    }

    private static Duplicate sameFileAs(String first) {
        return new Duplicate(
                Kind.SAME_FILE,
                UUID.fromString(first),
                Optional.of(Decision.SAME),
                Optional.of(Instant.EPOCH));
    }

    private static int moved(Tx tx) {
        return tx.one(MOVED, Binder.NONE, row -> row.getInt(1)).orElseThrow();
    }

    /** Its kind, its paper and its decision. Empty without a mark. */
    private String markOf(String document) {
        VaultRef vault = users.asUser(sub, TestVaults::mine);
        DocumentId id = new DocumentId(UUID.fromString(document));
        DocumentContentV1 content =
                vaults.withVault(
                        vault.id(),
                        (tx, ref, open) -> {
                            LockedDocument stored = documents.one(tx, ref, id).orElseThrow();
                            UUID upload = stored.uploadId().value();
                            return records.openBelow(
                                    open, new DocumentFormat(), stored.record(), upload);
                        });
        assertEquals("TEST-letter", content.name());
        return content.duplicate()
                .map(mark ->
                        mark.kind()
                                + " "
                                + mark.otherDocumentId()
                                + mark.decision().map(answer -> " " + answer).orElse(""))
                .orElse("");
    }

    private void change(String statement, String id) {
        int changed = users.asUser(sub, tx -> update(tx, statement, id));
        assertEquals(1, changed);
    }

    private static int update(Tx tx, String sql, String id) {
        return tx.update(sql, statement -> statement.setString(1, id));
    }

    private String text(String question, String id) {
        return users.asUser(
                sub,
                tx ->
                        tx.one(
                                        question,
                                        statement -> statement.setString(1, id),
                                        row -> row.getString(1))
                                .orElseThrow());
    }
}
