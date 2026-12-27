package docvault.service.document;

import static docvault.service.document.UploadCall.PDF;
import static docvault.service.document.UploadCall.answer;
import static docvault.service.document.UploadCall.assertRefused;
import static docvault.service.document.UploadCall.file;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.crypto.PaddingFrame;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.Tx;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The limits L11, L13, L15 and L16 of an announcement, each at the limit and one over it, and also
 * when the last place goes at the same time.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-20", "NFR-24", "NFR-57"})
class UploadLimitsTest {

    /** The limits that count rows. */
    enum Limit {
        L13("too_many_files") {
            @Override
            int fill(Tx tx) {
                return FilledVault.addPlans(tx, 99);
            }

            @Override
            int takeTheLastPlace(Tx tx) {
                return FilledVault.addPlans(tx, 1);
            }
        },
        L15("vault_full") {
            @Override
            int fill(Tx tx) {
                return FilledVault.addFile(
                        tx, "UPLOAD_FILE", "STORED", 5_000_000_000L - PaddingFrame.sizeFor(1));
            }

            @Override
            int takeTheLastPlace(Tx tx) {
                return FilledVault.addFile(tx, "UPLOAD_FILE", "STORED", 1);
            }
        },
        L16("vault_full") {
            @Override
            int fill(Tx tx) {
                return FilledVault.addDocuments(tx, 4_999);
            }

            @Override
            int takeTheLastPlace(Tx tx) {
                return FilledVault.addDocuments(tx, 1);
            }
        };

        private final String code;

        Limit(String code) {
            this.code = code;
        }

        /** Leaves room for one file of one byte. */
        abstract int fill(Tx tx);

        abstract int takeTheLastPlace(Tx tx);
    }

    private static TestUsers users;

    @Inject OpenVaults vaults;

    private String sub;
    private UploadCall browser;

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
        TestPlaces.free(vaults);
    }

    @Test
    void theLargestFileComesInAndOneByteMoreDoesNot() throws Exception {
        answer(201, browser.announce(file("TEST-a", 50_000_000, PDF)));
        assertRefused(413, "file_too_large", browser.announce(file("TEST-a", 50_000_001, PDF)));

        assertEquals("1 1 1 1", counts());
    }

    @ParameterizedTest
    @EnumSource
    void theLastPlaceIsFreeAndThenNoneIs(Limit limit) throws Exception {
        users.asUser(sub, limit::fill);
        answer(201, browser.announce());
        String full = counts();

        if (limit == Limit.L15) {
            // The file itself takes no space before its content comes.
            users.asUser(sub, limit::takeTheLastPlace);
        }
        assertRefused(422, limit.code, browser.announce());

        assertEquals(full, counts());
    }

    /** One byte more than L15 is over it, also when it is only padding. */
    @Test
    void theSizeOfAFileCountsWithItsPadding() throws Exception {
        users.asUser(sub, Limit.L15::fill);
        long next = 1;
        while (PaddingFrame.sizeFor(next) == PaddingFrame.sizeFor(1)) {
            next++;
        }

        assertRefused(422, "vault_full", browser.announce(file("TEST-a", next, PDF)));
        answer(201, browser.announce(file("TEST-a", next - 1, PDF)));
    }

    /**
     * Page images, and a file that nobody has ended, are no original files. The unfinished file
     * counts before the first byte of a content: {@link UploadRoomTest}.
     */
    @Test
    void onlyCompleteOriginalFilesCount() throws Exception {
        users.asUser(sub, tx -> FilledVault.addFile(tx, "PAGE_IMAGE", "STORED", 5_000_000_000L));
        users.asUser(sub, tx -> FilledVault.addFile(tx, "UPLOAD_FILE", "WRITING", 5_000_000_000L));

        answer(201, browser.announce());
    }

    /** An upload whose content came has no plan any more. */
    @Test
    void aCancelledPlanGivesItsPlaceBack() throws Exception {
        users.asUser(sub, tx -> FilledVault.addPlans(tx, 100));
        assertRefused(422, "too_many_files", browser.announce());

        users.asUser(
                sub,
                tx ->
                        tx.update(
                                """
                                UPDATE vault.deletion_task
                                   SET state = 'CANCELLED', finished_at = now()
                                 WHERE id = (SELECT id FROM vault.deletion_task LIMIT 1)
                                """,
                                Binder.NONE));

        answer(201, browser.announce());
    }

    @Test
    void theFilesOfAnotherUserDoNotCount() throws Exception {
        String other = users.add();
        TestUnlock.openNew(users, other);
        for (Limit limit : Limit.values()) {
            users.asUser(other, limit::fill);
            users.asUser(other, limit::takeTheLastPlace);
        }

        answer(201, browser.announce());
    }

    /**
     * The other one is not committed yet when the request comes, so it counts only after a wait.
     */
    @ParameterizedTest
    @EnumSource
    void theLastPlaceThatGoesAtTheSameTimeIsSeen(Limit limit) throws Exception {
        users.asUser(sub, limit::fill);

        List<HttpResponse<String>> answers =
                HeldVault.send(users, sub, limit::takeTheLastPlace, List.of(browser::announce));

        assertRefused(422, limit.code, answers.getFirst());
    }

    @Test
    void ofTwoAnnouncementsForTheLastPlaceOneComesIn() throws Exception {
        users.asUser(sub, Limit.L13::fill);

        List<HttpResponse<String>> answers =
                HeldVault.send(users, sub, tx -> 0, List.of(browser::announce, browser::announce));

        assertEquals(
                List.of(201, 422),
                answers.stream().map(HttpResponse::statusCode).sorted().toList());
        assertEquals("1 1 100 1", counts());
    }

    /** Its data key would be under the old key, and nobody could open the upload. */
    @Test
    void aNewKeyOfTheVaultRefusesTheAnnouncementThatWaited() throws Exception {
        List<HttpResponse<String>> answers =
                HeldVault.send(users, sub, HeldVault::changeTheKey, List.of(browser::announce));

        assertRefused(423, "vault_locked", answers.getFirst());
        assertEquals("0 0 0 0", counts());
    }

    private String counts() {
        return FilledVault.counts(users, sub);
    }
}
