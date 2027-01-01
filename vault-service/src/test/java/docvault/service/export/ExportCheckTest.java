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
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** T-VCO-09, POST /api/exports: one fresh check for one export (docs/spec/01, section 14). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-09", "FR-18"})
class ExportCheckTest {

    private static TestUsers users;

    @Inject OpenVaults vaults;
    @Inject ExportPlans plans;
    @Inject Sql sql;
    @Inject Pools pools;
    @Inject SignedInUser signedIn;
    @Inject ChangeSink changes;

    private TestFlag flag;
    private String sub;
    private ExportCall browser;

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
        flag = TestFlag.on(Features.EXPORT);
        sub = users.add();
        browser = new ExportCall(TestUnlock.openNew(users, sub));
    }

    @AfterEach
    void closeTheVaults() {
        flag.close();
        TestPlaces.free(vaults);
    }

    @Test
    void withoutACheckNothingStarts() throws Exception {
        assertRefused(403, "fresh_check_required", browser.startWithoutACheck());
        for (String check : List.of(UUID.randomUUID().toString(), "CANARY-check", "")) {
            assertRefused(403, "fresh_check_required", browser.start(check));
        }

        assertEquals(List.of(), ExportRows.lines(users, sub));
    }

    /** A check proves the code for one action, and the person has seen the name of this action. */
    @ParameterizedTest
    @EnumSource(
            value = CheckPurpose.class,
            names = {
                "REPLACE_VAULT_CODE",
                "REPLACE_RECOVERY_KEY",
                "LOST_METHOD",
                "GIVE_CONSENT",
                "DELETE_ACCOUNT"
            })
    void aCheckOfAnotherPurposeStartsNothing(CheckPurpose other) throws Exception {
        String check = browser.passed(other);

        assertRefused(403, "fresh_check_required", browser.start(check));

        assertEquals(List.of(), ExportRows.lines(users, sub));
        assertEquals(List.of(other + " PASSED"), ExportRows.checks(users, sub));
    }

    @Test
    void theCheckOfAnotherLoginOrUserStartsNothing() throws Exception {
        ExportCall phone = new ExportCall(TestUnlock.openAgain(sub));
        ExportCall ofB = new ExportCall(TestUnlock.openNew(users, users.add()));

        for (ExportCall other : List.of(phone, ofB)) {
            String check = other.passed(CheckPurpose.EXPORT);
            assertRefused(403, "fresh_check_required", browser.start(check));
            assertEquals(201, other.start(check).statusCode(), "its own login may use it");
        }
    }

    @Test
    void oneExportUsesOneCheckAndWritesOneLine() throws Exception {
        String check = browser.passed(CheckPurpose.EXPORT);

        assertEquals(201, browser.start(check).statusCode());

        assertEquals(List.of(ExportRows.ONE_LINE), ExportRows.lines(users, sub));
        assertEquals(List.of("EXPORT USED"), ExportRows.checks(users, sub));
        assertRefused(403, "fresh_check_required", browser.start(check));
        assertEquals(List.of(ExportRows.ONE_LINE), ExportRows.lines(users, sub));
    }

    /** The check, the line and the plan are there together, or none of them. */
    @Test
    void withoutItsLineNoExportStartsAndTheCheckIsStillGood() throws Exception {
        ExportId older = idOf(browser.started());
        String check = browser.passed(CheckPurpose.EXPORT);
        AppFaults faults = new AppFaults();
        QuarkusMock.installMockForInstance(faults.sql(pools, signedIn, changes), sql);

        faults.failAt("INSERT INTO audit.access_log");
        assertRefused(500, "internal_error", browser.start(check));
        assertEquals(List.of("EXPORT PASSED", "EXPORT USED"), ExportRows.checks(users, sub));
        assertEquals(List.of(ExportRows.ONE_LINE), ExportRows.lines(users, sub));
        assertTrue(plans.find(sub, older).isPresent(), "the older plan is as it was");

        faults.heal();
        assertEquals(201, browser.start(check).statusCode());
        assertFalse(plans.find(sub, older).isPresent(), "a new export ends the older one");
    }

    @Test
    void twoRequestsWithOneCheckGiveOneExport() throws Exception {
        String check = browser.passed(CheckPurpose.EXPORT);

        List<Integer> answers = together(() -> browser.start(check).statusCode());

        assertEquals(List.of(201, 403), answers.stream().sorted().toList());
        assertEquals(List.of(ExportRows.ONE_LINE), ExportRows.lines(users, sub));
    }

    /** Each has its own check, so both are right. The person keeps only one plan. */
    @Test
    void twoExportsAtOnceLeaveOnePlan() throws Exception {
        List<String> checks =
                List.of(browser.passed(CheckPurpose.EXPORT), browser.passed(CheckPurpose.EXPORT));
        List<Callable<ExportId>> requests = new ArrayList<>();
        for (String check : checks) {
            requests.add(() -> idOf(new JsonObject(browser.start(check).body())));
        }

        List<ExportId> ids = together(requests);

        assertEquals(1, ids.stream().filter(id -> plans.find(sub, id).isPresent()).count());
        assertEquals(
                List.of(ExportRows.ONE_LINE, ExportRows.ONE_LINE), ExportRows.lines(users, sub));
    }

    private static <T> List<T> together(Callable<T> request) throws Exception {
        return together(List.of(request, request));
    }

    private static <T> List<T> together(List<Callable<T>> requests) throws Exception {
        List<T> answers = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(requests.size())) {
            for (Future<T> answer : threads.invokeAll(requests)) {
                answers.add(answer.get());
            }
        }
        return answers;
    }
}
