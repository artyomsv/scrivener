package docvault.service.period;

import static docvault.service.period.FilingCall.answer;
import static docvault.service.period.FilingCall.assertRefused;
import static docvault.service.period.FilingCall.money;
import static docvault.service.period.FilingCall.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.service.account.TestUsers;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.db.StoredText;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.pack.ReadingPack;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What the user types into a return is in no log line and in no table in a readable form. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-80", "NFR-14"})
class FilingSecretsTest {

    /** The largest amount of the form. No other text of a log line looks like it. */
    private static final String AMOUNT = "999999999999.99";

    /** For the planted row. The rows of both tests are in the database at the same time. */
    private static final String PLANTED_AMOUNT = "888888888888.88";

    private static TestUsers users;

    @Inject OpenVaults vaults;

    private String sub;
    private FilingCall browser;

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
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    /** A good request, one with a wrong entry, one with an old version and a broken one. */
    @Test
    void amountTextAndNoteAreInNoLogAndNoTable() throws Exception {
        UUID id = users.asUser(sub, TestPeriods::addFiling).value();
        JsonObject amount = money(ReadingPack.OWN_AMOUNT, AMOUNT).put("note", "CANARY-note");
        JsonObject text = text(ReadingPack.OWN_TEXT, "CANARY-text");
        JsonObject unknown = text("CANARY-id", "CANARY-text");
        String broken = "{\"version\": 2, \"set\": [{\"CANARY-field\": " + AMOUNT + "}]}";

        String log =
                logOf(() -> {
                    answer(200, browser.set(id, 1, amount, text));
                    assertRefused(400, "invalid_field", browser.set(id, 2, amount, unknown));
                    assertRefused(409, "version_conflict", browser.set(id, 1, amount, text));
                    assertRefused(400, "malformed_request", browser.change(id, broken));
                    assertEquals(200, browser.get(id).statusCode());
                    return true;
                });

        assertTrue(log.contains("/api/filings/{filingId}"), log);
        for (String secret : List.of("CANARY-", AMOUNT, sub)) {
            assertFalse(log.contains(secret), log);
        }
        String tables = AllRows.text();
        for (String secret : List.of(AMOUNT, "CANARY-note", "CANARY-text")) {
            assertFalse(StoredText.isIn(tables, secret), secret);
        }
    }

    /** The planted fault: a return that nobody locked. The test above would see it. */
    @Test
    void aReadableReturnIsFound() throws Exception {
        OwnEntry amount =
                new OwnEntry(
                        ReadingPack.OWN_AMOUNT,
                        Optional.of(new Money(new BigDecimal(PLANTED_AMOUNT), "CHF")),
                        Optional.empty(),
                        Optional.of("CANARY-planted-note"));
        OwnEntry text =
                new OwnEntry(
                        ReadingPack.OWN_TEXT,
                        Optional.empty(),
                        Optional.of("CANARY-planted-text"),
                        Optional.empty());
        byte[] frame =
                new FilingFormat()
                        .write(
                                new FilingContentV1(
                                        UUID.randomUUID(),
                                        "TEST-1",
                                        List.of(amount, text),
                                        Optional.empty()));
        // The database wants the number of the format in the first byte.
        byte[] readable = ByteBuffer.allocate(frame.length + 1).put((byte) 1).put(frame).array();

        users.asUser(
                sub,
                tx -> {
                    TestPeriods.addFiling(tx);
                    return tx.update(
                            "UPDATE vault.filing SET locked_content = ?",
                            statement -> statement.setBytes(1, readable));
                });

        String tables = AllRows.text();
        for (String planted :
                List.of(PLANTED_AMOUNT, "CANARY-planted-note", "CANARY-planted-text")) {
            assertTrue(StoredText.isIn(tables, planted), planted);
        }
    }

    private static String logOf(Callable<Boolean> work) {
        return LogLines.ofRequests(
                        () -> {
                            try {
                                work.call();
                            } catch (Exception e) {
                                throw new IllegalStateException(e);
                            }
                        })
                .toString();
    }
}
