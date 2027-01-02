package docvault.service.vault;

import static docvault.service.vault.CheckSamples.GOOD_BODY;
import static docvault.service.vault.CheckSamples.assertRefused;
import static docvault.service.vault.CheckSamples.permitted;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.RestoredDatabase;
import docvault.service.deletion.DeletionTarget;
import docvault.service.deletion.Deletions;
import docvault.service.deletion.RestoredPlan;
import docvault.service.deletion.dao.DeletionTaskDao;
import docvault.service.log.LogLines;
import docvault.service.storage.MemoryList;
import docvault.service.vault.CheckRules.Request;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.UnlockCheckDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container.ExecResult;

/**
 * T-OPS-23: a person replaced a method after the backup, and its entry is in the delete list
 * (docs/spec/01, section 6.2). All of docs/spec/09, section 21, in a copy of the database with its
 * rows. OldMethodUnlockTest has the unlock over HTTP.
 */
@Covers({"FR-05", "NFR-54"})
class RestoredMethodTest {

    private static final MethodKind CODE = MethodKind.VAULT_CODE;
    private static final MethodKind PAPER = MethodKind.RECOVERY_KEY;

    private static final String TASKS =
            """
            SELECT concat_ws(' ', target_type, step, state, after_restore)
              FROM vault.deletion_task ORDER BY 1
            """;

    private TestVaults live;
    private String user;
    private String other;
    private RestoredDatabase database;
    private OneConnection restored;
    private RestoredPlan plan;

    @BeforeEach
    void restoreABackup() throws Exception {
        live = new TestVaults();
        user = addWithKeys();
        other = addWithKeys();
        database = RestoredDatabase.withRows("test_restore_method");
        // The tasks of other tests would run here too.
        database.ask("TRUNCATE vault.deletion_task");
        restored = database.connect();
        plan = new RestoredPlan(restored.of(() -> ""), new MemoryList());
    }

    @AfterEach
    void drop() throws Exception {
        live.close();
        restored.close();
        database.drop();
    }

    private String addWithKeys() {
        String sub = live.add();
        live.asUser(
                sub,
                tx -> {
                    TestKeys.put(tx, TestKeys.VAULT_KEY);
                    return true;
                });
        return sub;
    }

    @Test
    void theReplacedCodeIsRefusedAndTheRecoveryKeyOpensTheVault() throws Exception {
        addEntry(CODE);
        List<String> methods = texts(user, "SELECT id::text FROM vault.unlock_method ORDER BY 1");

        String log = startTheService();

        assertTrue(plan.isReady(), "the person can come after months");
        assertRefused(ErrorCode.UNLOCK_FAILED, unlock(user, CODE));
        permitted(unlock(user, PAPER));
        assertTrue(opens(PAPER, TestKeys.RECOVERY_KEY));
        permitted(unlock(other, CODE));
        assertEquals(
                methods,
                texts(user, "SELECT id::text FROM vault.unlock_method ORDER BY 1"),
                "a refusal deletes nothing");
        assertFalse(log.contains(user) || log.contains(other), "the log names a user");
        assertFalse(log.contains(methods.getFirst()) || log.contains(methods.getLast()), log);
    }

    /** The newer ones are not in the backup. Nothing else opens the papers. */
    @Test
    void whenBothWereReplacedBothOpenTheVault() throws Exception {
        addEntry(CODE);
        addEntry(PAPER);

        startTheService();

        permitted(unlock(user, CODE));
        permitted(unlock(user, PAPER));
        assertTrue(opens(CODE, TestKeys.CODE_KEY));
        assertEquals(RestoredUse.PERMITTED, useOf(CODE));
        assertEquals(RestoredUse.PERMITTED, useOf(PAPER));
    }

    /** Each call of the plan is a new start. A backup of today has the task too. */
    @Test
    void theTaskOutlivesANewStartAndASecondRestore() throws Exception {
        addEntry(CODE);
        startTheService();
        List<String> tasks = List.of("UNLOCK_METHOD NEW PLANNED t");
        assertEquals(tasks, texts(user, TASKS));

        assertTrue(plan.settle());
        assertEquals(tasks, texts(user, TASKS));
        startTheService();

        assertEquals(tasks, texts(user, TASKS), "one task for one method");
        assertRefused(ErrorCode.UNLOCK_FAILED, unlock(user, CODE));
    }

    /** The person does not have the recovery key any more. So the operator permits the old code. */
    @Test
    void theOperatorCanPermitTheOldMethodsOfOneVault() throws Exception {
        addEntry(CODE);
        plan.addRecord(DeletionTarget.UNLOCK_METHOD, vaultOf(other), methodOf(other, CODE));
        startTheService();

        assertWorks("old ones now: 1", database.permitOldMethods(user));
        assertWorks("old ones now: 0", database.permitOldMethods(user));

        permitted(unlock(user, CODE));
        assertEquals(RestoredUse.PERMITTED, useOf(CODE));
        assertRefused(ErrorCode.UNLOCK_FAILED, unlock(other, CODE));
        assertEquals(1, texts(other, TASKS).size());
        assertTrue(plan.isReady());
    }

    /** The wrong person asked, or the recovery key was found. What the delete list says stays. */
    @Test
    void theOperatorCanTakeThePermitBack() throws Exception {
        addEntry(CODE);
        startTheService();
        assertWorks("old ones now: 1", database.permitOldMethods(user));
        permitted(unlock(user, CODE));

        assertWorks("permits taken back: 1", database.takePermitBack(user));
        assertWorks("permits taken back: 0", database.takePermitBack(user));

        assertRefused(ErrorCode.UNLOCK_FAILED, unlock(user, CODE));
        permitted(unlock(user, PAPER));
        assertEquals(List.of("UNLOCK_METHOD NEW PLANNED t"), texts(user, TASKS));
    }

    @Test
    void thePermitNeedsAnOldMethodAndTheSuperuser() throws Exception {
        startTheService();
        assertStops("no old method", database.permitOldMethods(user));
        assertStops("no old method", database.permitOldMethods(""));
        assertStops("only the superuser", database.permitOldMethodsAs("docvault_migrate", user));
        assertEquals(List.of(), texts(user, TASKS));
    }

    private void addEntry(MethodKind kind) {
        plan.addRecord(DeletionTarget.UNLOCK_METHOD, vaultOf(user), methodOf(user, kind));
    }

    /** The script, the yes of a person and the first start. Gives the log. */
    private String startTheService() throws Exception {
        assertEquals(0, database.runScript("-v", "ai_cost=0").getExitCode());
        plan.confirm();
        return LogLines.of(() -> assertTrue(plan.settle())).toString();
    }

    /** Up to the key, as the first request with it. */
    private Decision<UnlockCheck> unlock(String sub, MethodKind kind) {
        CheckOwner owner = new CheckOwner(sub, "TEST-login");
        UnlockChecks checks =
                new UnlockChecks(
                        restored.of(() -> sub),
                        new VaultDao(),
                        new UnlockMethodDao(),
                        new UnlockCheckDao(),
                        methods());
        CheckView started =
                checks.start(
                        owner, false, new Request(CheckPurpose.UNLOCK, kind, Optional.empty()));
        return restored.asUser(
                sub, tx -> checks.accept(tx, owner, false, new CheckId(started.id()), GOOD_BODY));
    }

    private static RestoredMethods methods() {
        return new RestoredMethods(new Deletions(new DeletionTaskDao()));
    }

    private RestoredUse useOf(MethodKind kind) {
        MethodId method = new MethodId(methodOf(user, kind));
        return restored.asUser(
                user,
                tx -> {
                    VaultRef vault = new VaultDao().mine(tx).orElseThrow();
                    return methods()
                            .of(tx, vault, new UnlockMethodDao().all(tx, vault))
                            .get(method);
                });
    }

    private boolean opens(MethodKind kind, String key) {
        return restored.asUser(user, tx -> TestKeys.opens(tx, kind, key));
    }

    private UUID vaultOf(String sub) {
        return live.load(sub).id().value();
    }

    private UUID methodOf(String sub, MethodKind kind) {
        return UUID.fromString(
                live.asUser(
                                sub,
                                tx ->
                                        tx.list(
                                                "SELECT id::text FROM vault.unlock_method"
                                                        + " WHERE kind = '"
                                                        + kind
                                                        + "'",
                                                Binder.NONE,
                                                row -> row.getString(1)))
                        .getFirst());
    }

    private List<String> texts(String sub, String sql) {
        return restored.asUser(sub, tx -> tx.list(sql, Binder.NONE, row -> row.getString(1)));
    }

    private static void assertWorks(String text, ExecResult result) {
        assertEquals(0, result.getExitCode(), result.getStderr());
        assertTrue(result.getStdout().contains(text), result.getStdout());
    }

    private static void assertStops(String text, ExecResult result) {
        assertNotEquals(0, result.getExitCode());
        assertTrue(result.getStderr().contains(text), result.getStderr());
    }
}
