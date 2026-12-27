package docvault.service.account;

import static docvault.service.account.AccountSettingsTest.account;
import static docvault.service.account.AccountSettingsTest.changed;
import static docvault.service.account.AccountSettingsTest.newUser;
import static docvault.service.account.AccountSettingsTest.read;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.PoolSettings;
import docvault.service.db.RowLocks;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

/** PATCH /api/account while another request writes the same row. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-13", "FR-92"})
class AccountSettingsTogetherTest {

    @Test
    void twoChangesAtTheSameTimeKeepBoth() throws Exception {
        try (TestUsers users = new TestUsers();
                OneConnection other = new OneConnection();
                ExecutorService thread = Executors.newSingleThreadExecutor()) {
            String sub = users.add();
            TestBrowser browser = newUser(sub);
            Future<JsonObject> answer =
                    other.asUser(
                            sub,
                            tx -> {
                                tx.update("UPDATE vault.app_user SET language = 'de'", Binder.NONE);
                                Future<JsonObject> sent =
                                        thread.submit(() ->
                                                changed(browser, "{\"monthLimitMicros\": 10000}"));
                                RowLocks.untilOneWaits();
                                return sent;
                            });

            assertEquals(account("de", 10_000), answer.get());
            assertEquals(account("de", 10_000), read(browser));
        }
    }
}
