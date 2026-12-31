package docvault.service.document;

import static docvault.service.document.DocumentDeletionTest.assertGone;
import static docvault.service.document.TestCopies.sameFileAs;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.Tx;
import docvault.service.document.DocumentContentV1.Duplicate.Decision;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.TestUnlock;
import docvault.service.web.ChangesCall;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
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

    @Test
    void aReadCopyTakesThePlaceAndTheOthersNameIt() throws Exception {
        String upload = browser.stored();
        String first = UploadRows.documentOf(users, sub, upload);
        String older = copies.copyOf(first, ReadingState.STORED);
        String read = copies.copyOf(first, ReadingState.READ);
        String alone = copies.copyOf(UUID.randomUUID().toString(), ReadingState.READ);
        ChangesCall poll = ChangesCall.startedBy(browser.browser());

        assertGone(browser.deleteDocument(first, 1, true));

        assertEquals("", copies.markOf(read));
        assertEquals("SAME_FILE " + read, copies.markOf(older));
        assertEquals("2", copies.text(KEYS, read));
        assertEquals("2", copies.text(KEYS, older));
        assertEquals("1", copies.text(KEYS, alone));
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
     * Rules 1 and 4. The paper that goes is a copy itself, so its copy names its first paper and
     * nobody takes a place. The answer "another paper" was about the one that goes.
     */
    @Test
    void theCopyOfACopyNamesItsFirstPaperAndAnotherPaperLosesItsMark() throws Exception {
        String first = UploadRows.documentOf(users, sub, browser.stored());
        UploadId upload = copies.upload(ReadingState.READ);
        String middle = copies.addDocument(upload, Optional.of(sameFileAs(first)));
        copies.addDocument(upload, Optional.empty());
        String copy = copies.copyOf(middle, ReadingState.READ);
        String other =
                copies.addDocument(
                        copies.upload(ReadingState.READ),
                        Optional.of(TestCopies.mark(middle, Decision.DIFFERENT)));
        String before = copies.rowOf("document", first);

        assertGone(browser.deleteDocument(middle, 1, false));

        assertAll(
                () -> assertEquals("SAME_FILE " + first, copies.markOf(copy)),
                () -> assertEquals("", copies.markOf(other)),
                () -> assertEquals("2", copies.text(KEYS, copy)),
                () -> assertEquals("2", copies.text(KEYS, other)),
                () -> assertEquals(before, copies.rowOf("document", first)));
    }

    /**
     * Rule 5. The second document is a copy of the first one and older than all others, but it goes
     * in the same call, so it can not take the place. A blocked upload never counts, also when it
     * is the oldest of those that stay.
     */
    @Test
    void anUploadLeavesNoMarkToOneOfItsDocuments() throws Exception {
        String upload = browser.stored();
        String first = UploadRows.documentOf(users, sub, upload);
        String second =
                copies.addDocument(
                        new UploadId(UUID.fromString(upload)), Optional.of(sameFileAs(first)));
        String blocked = copies.copyOf(second, ReadingState.BLOCKED);
        String copy = copies.copyOf(second, ReadingState.STORED);

        assertGone(browser.deleteUpload(upload, 2, 2));

        assertEquals("", copies.markOf(copy));
        assertEquals("SAME_FILE " + copy, copies.markOf(blocked));
    }

    /** The service asks for the documents in parts. */
    @Test
    void theCopiesOfEachPartMove() throws Exception {
        String first = UploadRows.documentOf(users, sub, browser.stored());
        UploadId upload = new UploadId(UUID.fromString(browser.stored()));
        int count = CopyMarks.PART + 1;
        users.asUser(
                sub,
                tx -> {
                    for (int number = 0; number < count; number++) {
                        UploadRows.addDocument(tx, upload, Optional.of(sameFileAs(first)));
                    }
                    return count;
                });

        assertGone(browser.deleteDocument(first, 1, true));

        int moved = users.asUser(sub, CopyMarksTest::moved);
        assertEquals(count, moved);
    }

    private static int moved(Tx tx) {
        return tx.one(MOVED, Binder.NONE, row -> row.getInt(1)).orElseThrow();
    }
}
