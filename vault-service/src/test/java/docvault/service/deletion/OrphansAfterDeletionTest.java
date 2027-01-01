package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.OneConnection;
import docvault.service.db.Orphans;
import docvault.service.db.OwnDatabase;
import docvault.service.document.TestUploads;
import docvault.service.document.TestUploads.Rows;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * After each kind of deletion, no table and no file of the whole database is left without what it
 * belongs to. PeriodDeletionTest and ActiveKeyChangeTest ask the same for a year and for an unlock
 * method, DeletedFileTest for the requests of a person.
 *
 * <p>The database is an own one, because other tests leave damaged rows on purpose.
 */
@Covers({"FR-10", "NFR-55"})
class OrphansAfterDeletionTest {

    /** What goes, and the numbers of {@link TestUploads#counts} for what the user keeps. */
    enum Kind {
        ONE_DOCUMENT_OF_TWO(DeletionTarget.DOCUMENT, 2, "2 2 12 2 0"),
        THE_LAST_DOCUMENT(DeletionTarget.DOCUMENT, 1, "1 1 6 1 0"),
        AN_UPLOAD(DeletionTarget.UPLOAD, 2, "1 1 6 1 0"),
        AN_UPLOAD_THAT_NEVER_ENDED(DeletionTarget.UPLOAD, 0, "1 1 6 1 0");

        private final DeletionTarget target;
        private final int documents;
        private final String left;

        Kind(DeletionTarget target, int documents, String left) {
            this.target = target;
            this.documents = documents;
            this.left = left;
        }
    }

    /** Longer than L18, so no write goes on. */
    private static final int OLD = 120;

    private static OwnDatabase database;
    private static OneConnection connections;
    private static TestDeletions test;

    @BeforeAll
    static void start() throws Exception {
        database = new OwnDatabase();
        connections = new OneConnection(database.pools(), 4);
        test = new TestDeletions(connections);
    }

    @AfterAll
    static void stop() throws Exception {
        test.close();
        database.close();
    }

    @ParameterizedTest
    @EnumSource
    void aDeletionOfThePersonLeavesNoOrphan(Kind kind) throws Exception {
        String user = userWithAnUploadThatStays();
        userWithAnUploadThatStays();
        UUID gone = targetOf(user, kind);
        assertNoOrphan("before");

        test.deleteNow(user, kind.target, gone);
        assertNoOrphan("after the rows");

        test.run().round();
        assertNoOrphan("after the files");
        assertEquals(kind.left, test.counts(user));
    }

    /** By the clock, for example an upload that never got its content. */
    @ParameterizedTest
    @EnumSource
    void aPlannedDeletionLeavesNoOrphan(Kind kind) throws Exception {
        String user = userWithAnUploadThatStays();
        test.plan(user, kind.target, targetOf(user, kind));

        // The first round can add the task of the upload, and the second one ends it.
        test.run().round();
        test.run().round();

        assertNoOrphan("after the rounds");
        assertEquals(kind.left, test.counts(user));
    }

    /** With a second user who stays. */
    @Test
    void theDeletionOfAnAccountLeavesNoOrphan() throws Exception {
        String user = userWithAnUploadThatStays();
        userWithAnUploadThatStays();
        TestAccounts accounts = new TestAccounts(connections, test);
        accounts.start(user, "KEYS", "RUNNING");
        int files = test.store.files.size();

        accounts.run(user);

        assertEquals(List.of("ROWS RUNNING"), test.states(user));
        assertEquals("0 0 0 0 0", test.counts(user));
        assertEquals(files - 1, test.store.files.size());
        assertNoOrphan("after the account");
    }

    private static String userWithAnUploadThatStays() {
        String user = test.users.add();
        addValues(user, test.upload(user, 1));
        return user;
    }

    private static UUID targetOf(String user, Kind kind) {
        if (kind == Kind.AN_UPLOAD_THAT_NEVER_ENDED) {
            Rows unfinished = TestUploads.addUnfinished(test.users, user, OLD);
            test.store.files.put(unfinished.name(), new byte[1]);
            return unfinished.upload().value();
        }
        Rows rows = test.upload(user, kind.documents);
        addValues(user, rows);
        return kind.target == DeletionTarget.UPLOAD
                ? rows.upload().value()
                : rows.documents().getFirst().value();
    }

    /** Two versions, each with its own data key. */
    private static void addValues(String user, Rows rows) {
        TestUploads.addValues(test.users, user, rows, 1);
        TestUploads.addValues(test.users, user, rows, 2);
    }

    private static void assertNoOrphan(String moment) {
        assertAll(
                moment,
                () -> assertEquals(List.of(), Orphans.in(database::askForAll)),
                () ->
                        assertEquals(
                                List.of(),
                                Orphans.inStorage(database::askForAll, test.store.files.keySet())));
    }
}
