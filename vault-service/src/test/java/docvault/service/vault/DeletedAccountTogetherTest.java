package docvault.service.vault;

import static docvault.service.vault.AccountCall.answerOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.RowLocks;
import docvault.service.db.Tx;
import docvault.service.deletion.AccountRound;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.VaultClosingDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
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

    /** What an upload, a save or the start of a key change writes at its end. */
    private enum LastWrite {
        DATA_KEY(
                """
                INSERT INTO vault.data_key
                  (id, vault_id, record_type, record_id, part, version, epoch, locked_key)
                SELECT gen_random_uuid(), id, 'upload', gen_random_uuid(), 'content', 1, epoch,
                       '\\x01' FROM vault.vault
                """),
        OLD_VAULT_KEY(
                """
                INSERT INTO vault.old_vault_key (vault_id, old_epoch, new_epoch, locked_key)
                SELECT id, 1, 2, '\\x01' FROM vault.vault
                """),
        UNLOCK_METHOD(
                """
                INSERT INTO vault.unlock_method (id, vault_id, kind)
                SELECT gen_random_uuid(), id, 'VAULT_CODE' FROM vault.vault
                """);

        private final String sql;

        LastWrite(String sql) {
            this.sql = sql;
        }
    }

    /** Shorter than the lock limit of the role. */
    private static final long SECONDS = 4;

    private static final long LONG_SECONDS = 60;

    private static UnlockUsers users;

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;
    @Inject AccountRound round;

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
     * while the step KEYS holds the vault, so it waits for the end of this step.
     */
    @ParameterizedTest
    @EnumSource(LastWrite.class)
    void workThatPassedItsCheckWritesNoKeyAfterTheKeysWent(LastWrite last) throws Exception {
        AccountCall desktop = AccountCall.withAnOpenVault(user);
        VaultId vault = user.vault().id();
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch goOn = new CountDownLatch(1);
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<Integer> work =
                    thread.submit(() ->
                            vaults.withVault(
                                    vault,
                                    (tx, ref, open) -> {
                                        inside.countDown();
                                        await(goOn);
                                        return tx.update(last.sql, Binder.NONE);
                                    }));
            try {
                await(inside);
                answerOf(202, desktop.delete(desktop.passed(CheckPurpose.DELETE_ACCOUNT)));

                round.run(
                        user.sub,
                        whenTheKeysGo(() -> {
                            goOn.countDown();
                            RowLocks.untilOneWaits();
                        }));
            } finally {
                goOn.countDown();
            }
            ExecutionException refused =
                    assertThrows(
                            ExecutionException.class,
                            () -> work.get(LONG_SECONDS, TimeUnit.SECONDS));
            assertEquals(
                    ErrorCode.ACCOUNT_CLOSING,
                    assertInstanceOf(Refusal.class, refused.getCause()).code());
        }

        account.assertKeysAreGone();
        assertTrue(account.hasEntry());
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
