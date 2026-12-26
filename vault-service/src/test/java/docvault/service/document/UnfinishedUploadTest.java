package docvault.service.document;

import static docvault.service.document.UploadCall.answer;
import static docvault.service.document.UploadCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.PoolSettings;
import docvault.service.db.Sql;
import docvault.service.deletion.DeletionRound;
import docvault.service.deletion.DeletionSteps;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.vault.TestUnlock;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** L18, the whole way: the announcement over HTTP, an hour that passes, and a deletion round. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-20", "FR-32", "NFR-55"})
class UnfinishedUploadTest {

    private static final String GONE = "gone, 0, DONE";

    private static TestUsers users;

    @Inject Sql sql;
    @Inject DeletionSteps steps;
    @Inject OpenVaults vaults;
    @Inject TestStorage storage;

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
        storage.memory.fault = Optional.empty();
        TestPlaces.free(vaults);
    }

    @Test
    void anUploadWithoutContentIsGoneAfterAnHour() throws Exception {
        String id = browser.announced(9);

        afterMinutes(59);
        assertEquals("v1, 0, PLANNED", state(id));

        afterMinutes(1);
        assertEquals(GONE, state(id));
        assertRefused(404, "not_found", browser.put(id, UploadRows.content()));
    }

    @Test
    void aBrokenStreamLeavesNoFile() throws Exception {
        String id = browser.announced(9);
        storage.memory.afterPut =
                name -> {
                    throw new Refusal(ErrorCode.SERVICE_UNAVAILABLE);
                };
        assertRefused(503, "service_unavailable", browser.put(id, UploadRows.content()));
        storage.memory.afterPut = name -> {};
        assertEquals("v1, 0, PLANNED, DELETE_PENDING", state(id));

        afterMinutes(60);

        assertEquals(GONE, state(id));
    }

    /** The transaction that stores the file also cancels its deletion. */
    @Test
    void aFinishedUploadStays() throws Exception {
        String id = browser.announced(9);
        answer(200, browser.put(id, UploadRows.content()));

        afterMinutes(60);

        assertEquals("v2, 1, CANCELLED, STORED", state(id));
    }

    private void afterMinutes(int minutes) {
        int tasks = users.asUser(sub, tx -> DeletionRound.letPass(tx, minutes));
        assertEquals(1, tasks);
        DeletionRound.run(sql, steps);
    }

    private String state(String id) {
        return UploadRows.state(users, sub, id);
    }
}
