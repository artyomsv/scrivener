package docvault.service.period;

import static docvault.service.period.FilingCall.answer;
import static docvault.service.period.FilingCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.Tx;
import docvault.service.ops.TestCertificate;
import docvault.service.pack.ReadingPack;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.TestUnlock;
import docvault.service.vault.dao.VaultDao;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Two requests for one year at the same time. Only the row of the vault keeps them apart. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-33", "NFR-12"})
class PeriodTogetherTest {

    private static TestUsers users;

    @Inject OpenVaults vaults;

    private String sub;
    private PeriodCall browser;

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
        browser = new PeriodCall(new FilingCall(TestUnlock.openNew(users, sub)));
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    /**
     * Both requests have their own connection, and both wait. Without the lock, both read the years
     * first and wait only at their data key. Then two years are there, and this test is red.
     */
    @Test
    void twoRequestsAtTheSameTimeMakeOneYear() throws Exception {
        List<HttpResponse<String>> answers =
                Together.allWaitFor(
                        users,
                        sub,
                        PeriodTogetherTest::holdTheRow,
                        List.of(
                                () -> browser.create(1970, ReadingPack.ID),
                                () -> browser.create(1970, ReadingPack.ID)));

        boolean isFirst = answers.getFirst().statusCode() == 201;
        JsonObject made = answer(201, isFirst ? answers.getFirst() : answers.getLast());
        assertRefused(409, "state_conflict", isFirst ? answers.getLast() : answers.getFirst());
        assertEquals(new JsonArray().add(made), browser.all());
    }

    /** The request waits before it reads the years, so it sees the one that is committed then. */
    @Test
    void aRequestSeesTheYearThatItWaitedFor() throws Exception {
        List<HttpResponse<String>> answers =
                Together.allWaitFor(
                        users,
                        sub,
                        tx -> {
                            holdTheRow(tx);
                            return TestPeriods.add(tx);
                        },
                        List.of(() -> browser.create(ReadingPack.RETURN_YEAR, ReadingPack.ID)));

        assertRefused(409, "state_conflict", answers.getFirst());
        assertEquals(1, browser.all().size());
    }

    /**
     * The year that is there already has its data key under the new key then, so the open vault of
     * the request cannot open it. That is a locked vault, and no fault of the storage.
     */
    @Test
    void aNewKeyOfTheVaultRefusesTheRequestThatWaited() throws Exception {
        users.asUser(sub, TestPeriods::add);

        List<HttpResponse<String>> answers =
                Together.allWaitFor(
                        users,
                        sub,
                        PeriodTogetherTest::changeTheKey,
                        List.of(() -> browser.create(1971, ReadingPack.ID)));

        assertRefused(423, "vault_locked", answers.getFirst());
        String count = "SELECT count(*)::text FROM vault.period";
        assertEquals(
                List.of("1"),
                users.asUser(sub, tx -> tx.list(count, Binder.NONE, row -> row.getString(1))));
    }

    /** Reading goes on while another transaction holds the row. */
    @Test
    void theListDoesNotWait() throws Exception {
        UUID id = users.asUser(sub, TestPeriods::add).value();

        HttpResponse<String> list =
                users.asUser(
                        sub,
                        tx -> {
                            holdTheRow(tx);
                            return read();
                        });

        String first = answer(200, list).getJsonArray("items").getJsonObject(0).getString("id");
        assertEquals(id.toString(), first);
    }

    /** What another instance does: a new epoch, and then each data key follows. */
    private static int changeTheKey(Tx tx) {
        tx.update("UPDATE vault.vault SET epoch = epoch + 1", Binder.NONE);
        return tx.update("UPDATE vault.data_key SET epoch = epoch + 1", Binder.NONE);
    }

    private static boolean holdTheRow(Tx tx) {
        boolean isHeld = new VaultDao().lockMyRow(tx).isPresent();
        assertTrue(isHeld);
        return isHeld;
    }

    private HttpResponse<String> read() {
        try {
            return browser.getAll("");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
