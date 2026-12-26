package docvault.service.period;

import static docvault.service.period.FilingCall.answer;
import static docvault.service.period.FilingCall.assertRefused;
import static docvault.service.period.FilingCall.money;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.pack.ReadingPack;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.TestUnlock;
import docvault.service.web.ChangesCall;

import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

/** A new year, and a new and a changed return, in the change feed. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("FR-80")
class FilingChangesTest {

    private static final JsonObject ENTRY = money(ReadingPack.OWN_AMOUNT, "0.01");

    private static TestUsers users;

    @Inject OpenVaults vaults;

    private String sub;
    private FilingCall browser;
    private ChangesCall poll;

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
        browser = new FilingCall(TestUnlock.openNew(users, sub));
        poll = ChangesCall.startedBy(browser.browser());
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @Test
    void aNewYearIsAChangeWithTheVersionOne() throws Exception {
        PeriodCall years = new PeriodCall(browser);
        UUID key = UUID.randomUUID();
        String body = PeriodCall.body(1970, ReadingPack.ID);
        String id = answer(201, years.create(key, body)).getString("id");
        assertEquals(List.of("period " + id + " 1"), poll.nextItems());
        answer(201, years.create(key, body));
        assertRefused(409, "state_conflict", years.create(UUID.randomUUID(), body));
        assertEquals(List.of(), poll.nextItems());
    }

    @Test
    void aNewReturnIsAChangeWithTheVersionOne() throws Exception {
        PeriodId period = users.asUser(sub, TestPeriods::add);
        UUID key = UUID.randomUUID();
        String id = answer(201, browser.create(period, key)).getString("id");
        assertEquals(List.of("filing " + id + " 1"), poll.nextItems());
        answer(201, browser.create(period, key));
        assertRefused(409, "state_conflict", browser.create(period, UUID.randomUUID()));
        assertEquals(List.of(), poll.nextItems());
    }

    @Test
    void aChangedReturnIsAChangeWithItsNewVersion() throws Exception {
        UUID id = users.asUser(sub, TestPeriods::addFiling).value();
        answer(200, browser.set(id, 1, ENTRY));
        assertEquals(List.of("filing " + id + " 2"), poll.nextItems());
        assertRefused(409, "version_conflict", browser.set(id, 1, ENTRY));
        assertEquals(List.of(), poll.nextItems());
    }
}
