package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.made;
import static docvault.service.vault.VaultCall.postBy;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.crypto.KeyBytes;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;

/** Made-up users. Most have an ACTIVE vault that its two unlock keys open. */
final class UnlockUsers implements AutoCloseable {

    private static final String LOG =
            """
            SELECT action FROM audit.access_log
             WHERE log_user_id = (SELECT log_user_id FROM vault.app_user
                                   WHERE sub = current_setting('docvault.sub'))
             ORDER BY id
            """;

    final TestUsers users;
    final OneConnection connection = new OneConnection();

    UnlockUsers() {
        this(new TestUsers());
    }

    UnlockUsers(TestUsers users) {
        this.users = users;
    }

    /** One of them, with a browser that is logged in and has no vault cookie. */
    final class User {

        final String sub = users.add();
        final UnlockCall browser;

        private User() throws IOException, InterruptedException {
            browser = UnlockCall.logIn(sub, Instant.now());
        }

        void putKeys(KeyBytes vaultKey) {
            connection.asUser(
                    sub,
                    tx -> {
                        TestKeys.put(tx, vaultKey);
                        return true;
                    });
        }

        /** The right key for the active vault code. */
        HttpResponse<String> unlock() throws Exception {
            return browser.unlock(MethodKind.VAULT_CODE, TestKeys.CODE_KEY);
        }

        VaultRef vault() {
            return connection.asUser(sub, tx -> new VaultDao().mine(tx).orElseThrow());
        }

        int sessions() {
            return texts("SELECT id::text FROM session.vault_session").size();
        }

        /** The states of all checks. */
        List<String> checks() {
            return texts("SELECT state FROM session.unlock_check ORDER BY state");
        }

        List<String> accessLog() {
            return texts(LOG);
        }

        List<String> texts(String sql) {
            return connection.asUser(sub, tx -> tx.list(sql, Binder.NONE, row -> row.getString(1)));
        }

        /** Changes one row. */
        void change(String sql) {
            int changed = connection.asUser(sub, tx -> tx.update(sql, Binder.NONE));
            assertEquals(1, changed, sql);
        }

        void assertNoSession(int status, String code, HttpResponse<String> answer) {
            assertRefused(status, code, answer);
            assertEquals(List.of(), UnlockCall.vaultCookies(answer));
            assertEquals(0, sessions());
        }
    }

    User add() throws Exception {
        User user = new User();
        users.addVault(user.sub, "ACTIVE");
        user.putKeys(TestKeys.VAULT_KEY);
        return user;
    }

    /** A user at the start of the set-up, with a new vault that has no key. */
    User addWithNewVault() throws Exception {
        User user = new User();
        made(postBy(user.browser.browser(), "{}"));
        return user;
    }

    /** For a place that permits no checked exception. */
    static <T> T done(Callable<T> work) {
        try {
            return work.call();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        users.close();
        connection.close();
    }
}
