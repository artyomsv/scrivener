package docvault.service.vault;

import static docvault.service.vault.AccountCall.answerOf;
import static docvault.service.vault.VaultCall.made;
import static docvault.service.vault.VaultCall.postBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.ContentPart;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.RowLocks;
import docvault.service.db.Tx;
import docvault.service.deletion.AccountRound;
import docvault.service.deletion.DeletionRound;
import docvault.service.log.LogLines;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.VaultClosingDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Two at the same time: a second run, and work that passed its check before the deletion. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-16", "NFR-55"})
class DeletedAccountTogetherTest {

    /** What other work does to the vault at its end, and why this is refused. */
    private enum LastWrite {
        /** An upload or a save. It waits for the vault. Its second try finds the vault locked. */
        DATA_KEY(ErrorCode.VAULT_LOCKED, true),
        /** The start of a key change, before it writes the old key. Its epoch is gone already. */
        NEXT_VAULT_KEY(ErrorCode.KEY_CHANGE_RUNNING, false);

        private final ErrorCode refusal;
        private final boolean doesWait;

        LastWrite(ErrorCode refusal, boolean doesWait) {
            this.refusal = refusal;
            this.doesWait = doesWait;
        }
    }

    /** The user, the task and the vault. */
    private static final String ALL =
            """
            SELECT concat_ws(' ', u.state, t.step, t.state, v.id, v.state)
              FROM vault.app_user u
              JOIN vault.deletion_task t ON t.sub = u.sub
              JOIN vault.vault v ON v.owner_sub = u.sub
            """;

    private static final DataKeyName NAME =
            new DataKeyName("upload", UUID.randomUUID(), ContentPart.CONTENT, 1);

    /** Shorter than the lock limit of the role. */
    private static final long SECONDS = 4;

    private static final long LONG_SECONDS = 60;

    private static UnlockUsers users;

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;
    @Inject AccountRound round;
    @Inject KeyChangeStart keyChange;

    private TestFlag flag;
    private ClosingAccount account;
    private User user;

    @BeforeAll
    static void connect() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @BeforeEach
    void turnTheFlagOn() throws Exception {
        flag = TestFlag.on(Features.ACCOUNT_DELETION);
        account = ClosingAccount.add(users, storage.deleted);
        user = account.user();
    }

    @AfterEach
    void closeTheVaults() {
        flag.close();
        TestPlaces.free(vaults);
    }

    /**
     * The work has asked for its session before the deletion, and it holds no row yet. It writes
     * while the step KEYS holds the vault, before the keys are gone for others.
     */
    @ParameterizedTest
    @EnumSource(LastWrite.class)
    void workThatPassedItsCheckWritesNoKeyAfterTheKeysWent(LastWrite last) throws Exception {
        AccountCall desktop = AccountCall.withAnOpenVault(user);
        VaultId vault = user.vault().id();
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch goOn = new CountDownLatch(1);
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<Boolean> work =
                    thread.submit(() ->
                            vaults.withVault(
                                    vault,
                                    (tx, ref, open) -> {
                                        inside.countDown();
                                        await(goOn);
                                        write(tx, ref, last);
                                        return true;
                                    }));
            try {
                await(inside);
                answerOf(202, desktop.delete(desktop.passed(CheckPurpose.DELETE_ACCOUNT)));

                round.run(
                        user.sub,
                        whenTheKeysGo(() -> {
                            goOn.countDown();
                            if (last.doesWait) {
                                RowLocks.untilOneWaits();
                            } else {
                                refusalOf(work);
                            }
                        }));
            } finally {
                goOn.countDown();
            }
            assertEquals(last.refusal, refusalOf(work));
        }

        account.assertKeysAreGone();
        assertTrue(account.hasEntry());
    }

    private static ErrorCode refusalOf(Future<Boolean> work) {
        ExecutionException refused =
                assertThrows(
                        ExecutionException.class, () -> work.get(LONG_SECONDS, TimeUnit.SECONDS));
        return assertInstanceOf(Refusal.class, refused.getCause()).code();
    }

    private void write(Tx tx, VaultRef vault, LastWrite last) {
        switch (last) {
            case DATA_KEY -> new DataKeyDao().add(tx, vault, NAME, ClosingAccount.lockedKey());
            case NEXT_VAULT_KEY -> keyChange.nextEpoch(tx, vault);
        }
    }

    /**
     * The task names no vault, or the one before the restart of the set-up. A line in the log would
     * say that it names the vault of somebody else.
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aCancelAndANewVaultAfterTheReadAreNoFault(boolean isInSetUp) throws Exception {
        String sub = isInSetUp ? users.addWithNewVault().sub : users.users.add();
        AccountCall browser = AccountCall.withAFreshLogin(sub);
        answerOf(202, browser.delete());
        users.connection.asUser(sub, tx -> DeletionRound.letPass(tx, ClosingAccount.WAIT));
        Runnable started = round.afterItsRead(sub);
        answerOf(200, browser.cancel());
        String body = isInSetUp ? "{\"restart\": true}" : "{}";
        String vault = made(postBy(browser.browser(), body)).getString("id");

        List<JsonObject> lines = LogLines.of(started);

        assertFalse(lines.toString().contains("deletion_run_failed"), lines::toString);
        assertEquals(
                List.of("ACTIVE NEW CANCELLED " + vault + " SETUP"),
                users.connection.asUser(
                        sub, tx -> tx.list(ALL, Binder.NONE, row -> row.getString(1))));
    }

    /** The second run has read the same task. It waits for nobody and does nothing. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aSecondRunDuringAStepDoesNothing(boolean isAtTheKeys) throws Exception {
        account.askAndWait();
        VaultClosing slow =
                isAtTheKeys
                        ? whenTheKeysGo(this::secondRun)
                        : new VaultClosing(new VaultClosingDao()) {
                            @Override
                            public void close(Tx tx, VaultRef vault) {
                                super.close(tx, vault);
                                secondRun();
                            }
                        };

        round.run(user.sub, slow);

        account.assertKeysAreGone();
        assertTrue(account.hasEntry());
    }

    private void secondRun() {
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Runnable run =
                    () -> {
                        round.run(user.sub);
                        assertFalse(account.hasEntry(), "the keys are not gone for others yet");
                    };
            thread.submit(run).get(SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("the second run does not stay out of the way", e);
        }
    }

    /** Does this in the step KEYS, before its transaction ends. */
    private static VaultClosing whenTheKeysGo(Runnable then) {
        return new VaultClosing(new VaultClosingDao()) {
            @Override
            public void deleteKeys(Tx tx, VaultRef vault) {
                super.deleteKeys(tx, vault);
                then.run();
            }
        };
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(LONG_SECONDS, TimeUnit.SECONDS), "the other one did not come");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
