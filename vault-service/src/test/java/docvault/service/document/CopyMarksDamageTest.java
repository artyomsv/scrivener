package docvault.service.document;

import static docvault.service.document.DocumentDeletionTest.assertGone;
import static docvault.service.document.TestCopies.sameFileAs;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.ForeignChange;
import docvault.service.db.PoolSettings;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A record that does not open, beside a deletion that moves marks (docs/spec/05, section 11.3). It
 * is one without its key, one with other bytes, or one that a newer version wrote.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-10", "FR-26", "FR-27"})
class CopyMarksDamageTest {

    private static final String NO_KEY = "DELETE FROM vault.data_key WHERE record_id = ?::uuid";

    /** For the table and the new content. */
    private static final String CONTENT =
            "UPDATE vault.%s SET locked_content = %s WHERE id = ?::uuid";

    private static final List<String> CONTENTS =
            List.of("'\\x01'", "set_byte(locked_content, 0, 2)");

    private static TestUsers users;

    @Inject OpenVaults vaults;
    @Inject LockedRecords records;

    private String sub;
    private UploadCall browser;
    private TestCopies copies;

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
        copies = new TestCopies(users, sub, vaults, records);
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    /** Such a document keeps its mark, and nobody writes over it. */
    @Test
    void aDocumentThatDoesNotOpenStopsNoDeletion() throws Exception {
        String first = UploadRows.documentOf(users, sub, browser.stored());
        String copy = copies.copyOf(first, ReadingState.READ);
        List<String> damaged = new ArrayList<>();
        damaged.add(copies.copyOf(first, ReadingState.READ));
        copies.change(NO_KEY, damaged.getFirst());
        for (String content : CONTENTS) {
            damaged.add(copies.copyOf(first, ReadingState.READ));
            copies.change(CONTENT.formatted("document", content), damaged.getLast());
        }
        List<String> before = rowsOf("document", damaged);

        List<Integer> counts = countsOfTheDeletion(first);

        assertAll(
                () -> assertEquals("", copies.markOf(copy)),
                () -> assertEquals(List.of(3), counts),
                () -> assertEquals(before, rowsOf("document", damaged)));
    }

    /**
     * Nobody knows if such an upload is read or blocked, so its copy can not take the place: here
     * it is the older one and would take it. Its document opens, so its mark moves like the others.
     *
     * @param damage 0 without the key, 1 and 2 with one of the other contents
     */
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void aCopyWhoseUploadDoesNotOpenCanNotTakeThePlace(int damage) throws Exception {
        String first = UploadRows.documentOf(users, sub, browser.stored());
        UploadId closed = copies.upload(ReadingState.READ);
        String older = copies.addDocument(closed, Optional.of(sameFileAs(first)));
        String copy = copies.copyOf(first, ReadingState.STORED);
        String upload = closed.value().toString();
        copies.change(
                damage == 0 ? NO_KEY : CONTENT.formatted("upload", CONTENTS.get(damage - 1)),
                upload);
        String before = copies.rowOf("upload", upload);

        List<Integer> counts = countsOfTheDeletion(first);

        assertAll(
                () -> assertEquals("", copies.markOf(copy)),
                () -> assertEquals("SAME_FILE " + copy, copies.markOf(older)),
                () -> assertEquals(List.of(1), counts),
                () -> assertEquals(before, copies.rowOf("upload", upload)));
    }

    /**
     * Somebody with the database put a copy below another upload that is read. Nobody knows where
     * the copy belongs. So it does not take the place, though that upload is the older one, and
     * nobody writes over it.
     */
    @Test
    void aCopyBelowAnotherUploadCanNotTakeThePlace() throws Exception {
        String first = UploadRows.documentOf(users, sub, browser.stored());
        UploadId other = copies.upload(ReadingState.READ);
        String moved = copies.copyOf(first, ReadingState.READ);
        String copy = copies.copyOf(first, ReadingState.STORED);
        ForeignChange.make(
                "UPDATE vault.document SET upload_id = '%s' WHERE id = '%s'"
                        .formatted(other.value(), moved));
        String before = copies.rowOf("document", moved);

        List<Integer> counts = countsOfTheDeletion(first);

        assertAll(
                () -> assertEquals("", copies.markOf(copy)),
                () -> assertEquals(List.of(1), counts),
                () -> assertEquals(before, copies.rowOf("document", moved)));
    }

    /** The numbers of the lines that say how many records did not open. Each one is a warning. */
    private List<Integer> countsOfTheDeletion(String document) {
        return LogLines.ofRequests(() -> delete(document)).stream()
                .filter(line -> "document_marks_not_read".equals(line.getString("event")))
                .map(line -> "WARN".equals(line.getString("level")) ? line.getInteger("count") : -1)
                .toList();
    }

    private void delete(String document) {
        try {
            assertGone(browser.deleteDocument(document, 1, true));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private List<String> rowsOf(String table, List<String> ids) {
        return ids.stream().map(id -> copies.rowOf(table, id)).toList();
    }
}
