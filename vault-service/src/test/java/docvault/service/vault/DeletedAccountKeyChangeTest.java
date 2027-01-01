package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.deletion.AccountRound;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.period.TestPeriods;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** The deletion of an account whose vault key is changing (docs/spec/02, section 14.2). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-16", "NFR-55"})
class DeletedAccountKeyChangeTest {

    /** How far the key change is when the deletion comes. */
    private enum Progress {
        STARTED("KEY_CHANGED 0 of 3", 1),
        IN_THE_MIDDLE("RELOCKING 1 of 3", 1),
        STOPPED("RELOCKING 1 of 3 stopped", 1),
        ENDED("DONE 3 of 3", 0);

        private final String state;
        private final int oldKeys;

        Progress(String state, int oldKeys) {
            this.state = state;
            this.oldKeys = oldKeys;
        }
    }

    private static KeyChangeUsers users;

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;
    @Inject AccountRound round;
    @Inject TestKeyChange work;

    private TestFlag flag;
    private User user;

    @BeforeAll
    static void connect() {
        users = new KeyChangeUsers();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    /** Three rows of the old epoch: two years and a label. */
    @BeforeEach
    void startAKeyChange() throws Exception {
        flag = TestFlag.on(Features.ACCOUNT_DELETION);
        user = users.open();
        for (int year = 0; year < 2; year++) {
            users.users.connection.asUser(user.sub, TestPeriods::add);
        }
        users.replaceTheCodeWithALabel(user);
    }

    @AfterEach
    void closeTheVaults() {
        flag.close();
        TestPlaces.free(vaults);
    }

    @ParameterizedTest
    @EnumSource(Progress.class)
    void noKeyOfAKeyChangeIsLeftAndNoneComesAgain(Progress progress) throws Exception {
        KeyChangeRun worker = work.worker(1);
        bringTo(progress, worker);
        assertEquals(List.of(progress.state), TestKeyChange.state(user));
        assertEquals(progress.oldKeys, TestKeyChange.oldKeys(user));
        ClosingAccount account = new ClosingAccount(users.users, user, storage.deleted);
        account.askAndWait();

        round.run(user.sub);

        account.assertKeysAreGone();
        assertTrue(account.hasEntry());

        List<JsonObject> lines = TestKeyChange.finish(worker, user);

        account.assertKeysAreGone();
        assertEquals(List.of(progress.state), TestKeyChange.state(user));
        assertEquals(List.of(), TestKeyChange.codesOf("security_alarm", lines));
        for (String key : List.of(KeyChangeUsers.NEW_KEY, TestKeys.CODE_KEY)) {
            assertRefused(409, "account_closing", user.browser.unlock(MethodKind.VAULT_CODE, key));
        }
    }

    private void bringTo(Progress progress, KeyChangeRun worker) {
        if (progress == Progress.ENDED) {
            TestKeyChange.finish(worker, user);
        } else if (progress != Progress.STARTED) {
            // The begin, and one row.
            TestKeyChange.step(worker, user);
            TestKeyChange.step(worker, user);
        }
        if (progress == Progress.STOPPED) {
            user.change("UPDATE vault.key_change SET stopped_at = now()");
        }
    }
}
