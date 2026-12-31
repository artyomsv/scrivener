package docvault.service.document;

import static docvault.service.document.DocumentDeletionTest.assertGone;
import static docvault.service.document.TestCopies.sameFileAs;
import static docvault.service.document.UploadCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.PoolSettings;
import docvault.service.db.Tx;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The marks are read only when the deletion holds the row of the vault (docs/spec/02, rule R4). A
 * mark that was read before can be old, and then a copy names a paper that is gone.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-10", "FR-26", "FR-27"})
class CopyMarksTogetherTest {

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

    /** The deletion did not see these copies when it came, and they must not name what it takes. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void copiesThatCameDuringTheWaitGetTheirNewMarks(boolean isUpload) throws Exception {
        String upload = browser.stored();
        String first = UploadRows.documentOf(users, sub, upload);
        AtomicReference<String> read = new AtomicReference<>();
        AtomicReference<String> unread = new AtomicReference<>();

        List<HttpResponse<String>> answers =
                HeldVault.send(
                        users,
                        sub,
                        tx -> {
                            unread.set(copyOf(tx, first, ReadingState.STORED));
                            read.set(copyOf(tx, first, ReadingState.READ));
                            return 2;
                        },
                        List.of(() ->
                                isUpload
                                        ? browser.deleteUpload(upload, 2, 1)
                                        : browser.deleteDocument(first, 1, true)));

        assertGone(answers.getFirst());
        assertEquals("", copies.markOf(read.get()));
        assertEquals("SAME_FILE " + read.get(), copies.markOf(unread.get()));
    }

    /**
     * The copy that would take the place goes at the same time as its first paper. When the first
     * paper goes first, the copy has a new version, and its deletion is about an old one. When the
     * copy goes first, the other copy takes the place.
     */
    @Test
    void whenAPaperAndItsCopyGoAtTheSameTimeNoMarkNamesOneOfThem() throws Exception {
        String first = UploadRows.documentOf(users, sub, browser.stored());
        UploadId upload = copies.upload(ReadingState.READ);
        String best = copies.addDocument(upload, Optional.of(sameFileAs(first)));
        copies.addDocument(upload, Optional.empty());
        String other = copies.copyOf(first, ReadingState.STORED);

        List<HttpResponse<String>> answers =
                HeldVault.send(
                        users,
                        sub,
                        tx -> 0,
                        List.of(
                                () -> browser.deleteDocument(first, 1, true),
                                () -> browser.deleteDocument(best, 1, false)));

        assertGone(answers.getFirst());
        List<String> left = copies.documents();
        if (answers.getLast().statusCode() == 204) {
            assertEquals(List.of(""), marksOf(left, other));
        } else {
            assertRefused(409, "version_conflict", answers.getLast());
            assertEquals(List.of("", "SAME_FILE " + best), marksOf(left, best, other));
        }
    }

    private static String copyOf(Tx tx, String first, ReadingState state) {
        return TestCopies.copyOf(tx, first, state).toString();
    }

    /** The marks of these documents. No document that is left names a paper that is gone. */
    private List<String> marksOf(List<String> left, String... documents) {
        assertTrue(left.containsAll(List.of(documents)), "a copy that nobody deleted is gone");
        for (String document : left) {
            // A mark that moved has no decision, so the ID is its end.
            String mark = copies.markOf(document);
            String named = mark.substring(mark.indexOf(' ') + 1);
            assertTrue(mark.isEmpty() || left.contains(named), "a mark names a gone paper");
        }
        return Stream.of(documents).map(copies::markOf).toList();
    }
}
