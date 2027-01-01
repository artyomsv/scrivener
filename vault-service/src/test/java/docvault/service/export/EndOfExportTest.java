package docvault.service.export;

import static docvault.service.export.ExportCall.assertRefused;
import static docvault.service.export.ExportCall.idOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.AppFaults;
import docvault.service.db.ChangeSink;
import docvault.service.db.PoolSettings;
import docvault.service.db.Pools;
import docvault.service.db.SignedInUser;
import docvault.service.db.Sql;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.CheckPurpose;
import docvault.service.vault.TestUnlock;
import docvault.service.web.TestClock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * T-DOC-19: what ends the plan of an export in the running service, and what does not (05, 18.1).
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-06", "FR-09"})
class EndOfExportTest {

    private interface Work {
        void run() throws Exception;
    }

    private static TestUsers users;

    @Inject OpenVaults vaults;
    @Inject ExportPlans plans;
    @Inject TestClock clock;
    @Inject Sql sql;
    @Inject Pools pools;
    @Inject SignedInUser signedIn;
    @Inject ChangeSink changes;

    private TestFlag flag;
    private TestFlag deletion;
    private String sub;
    private ExportCall desktop;
    private ExportCall phone;

    /** Another user with an export, which must always stay. */
    private String b;

    private ExportId ofB;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new TestUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void openTheVaults() throws Exception {
        flag = TestFlag.on(Features.EXPORT);
        deletion = TestFlag.on(Features.ACCOUNT_DELETION);
        sub = users.add();
        desktop = new ExportCall(TestUnlock.openNew(users, sub));
        phone = new ExportCall(TestUnlock.openAgain(sub));
        b = users.add();
        ofB = idOf(new ExportCall(TestUnlock.openNew(users, b)).started());
    }

    @AfterEach
    void closeTheVaults() {
        flag.close();
        deletion.close();
        TestPlaces.free(vaults);
    }

    /** The next part needs an open vault, but no new check. */
    @Test
    void aLockLeavesThePlan() throws Exception {
        ExportId id = idOf(desktop.started());

        desktop.lock("THIS");
        assertTrue(isThere(id));
        phone.lock("THIS");
        assertTrue(isThere(id));
        TestPlaces.free(vaults);
        assertTrue(isThere(id));
    }

    @Test
    void lockEverywhereEndsThePlanAlsoFromAnotherBrowser() throws Exception {
        ExportId id = idOf(desktop.started());

        phone.lock("ALL");

        assertFalse(isThere(id));
        assertTrue(plans.find(b, ofB).isPresent());
    }

    /** The export is committed, and its plan is not in the memory yet. */
    @Test
    void lockEverywhereInTheMiddleOfAnExportLeavesNoPlan() throws Exception {
        String check = desktop.passed(CheckPurpose.EXPORT);
        int before = plans.size();
        afterTheNextCommit(() -> phone.lock("ALL"));

        assertRefused(423, "vault_locked", desktop.start(check));

        assertEquals(before, plans.size());
        assertTrue(plans.find(b, ofB).isPresent());
    }

    @Test
    void thePlanEndsAfterFourHours() throws Exception {
        ExportId id = idOf(desktop.started());

        clock.skip(Duration.ofHours(4).minusMinutes(1));
        assertTrue(isThere(id));
        clock.skip(Duration.ofMinutes(1));
        assertFalse(isThere(id));
    }

    /** When the browser gets the answer of the logout, the plan is gone. */
    @Test
    void aLogoutEndsThePlanOfItsLogin() throws Exception {
        ExportId id = idOf(desktop.started());

        phone.logOut();
        assertTrue(isThere(id));
        desktop.logOut();
        assertFalse(isThere(id));
        assertTrue(plans.find(b, ofB).isPresent());
    }

    @Test
    void theDeletionOfTheAccountEndsThePlan() throws Exception {
        ExportId id = idOf(desktop.started());

        phone.deleteTheAccount();

        assertFalse(isThere(id));
        assertTrue(plans.find(b, ofB).isPresent());
    }

    /** The plan is kept after the commit, so its real end is later than this moment and 4 hours. */
    @Test
    void theAnswerNamesNoLaterEndThanTheRealOne() throws Exception {
        String check = desktop.passed(CheckPurpose.EXPORT);
        AtomicReference<Instant> committed = new AtomicReference<>();
        afterTheNextCommit(
                () -> {
                    committed.set(Instant.now());
                    // The answer is cut to milliseconds, so a shorter time could hide a fault.
                    Thread.sleep(5);
                });

        Instant endsAt = new JsonObject(desktop.start(check).body()).getInstant("endsAt");

        Instant latest = committed.get().plus(Duration.ofHours(4));
        assertFalse(endsAt.isAfter(latest), () -> endsAt + " is after " + latest);
    }

    /** The work runs when an export is committed, and its plan is not in the memory yet. */
    private void afterTheNextCommit(Work work) {
        AppFaults moment = new AppFaults();
        QuarkusMock.installMockForInstance(moment.sql(pools, signedIn, changes), sql);
        moment.afterTheCommitOf(
                "INSERT INTO audit.access_log",
                () -> {
                    try {
                        work.run();
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                });
    }

    private boolean isThere(ExportId id) {
        return plans.find(sub, id).isPresent();
    }
}
