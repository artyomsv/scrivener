package docvault.service.period;

import static docvault.service.period.FilingCall.answer;
import static docvault.service.period.FilingCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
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
import java.nio.ByteBuffer;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The year is in no log line, in no address and in no table in a readable form. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-33", "NFR-14"})
class PeriodSecretsTest {

    /** No other test uses these years. */
    private static final int YEAR = 2087;

    private static final int PLANTED_YEAR = 2088;

    /** A random ID can hold the four digits of a year. */
    private static final Pattern ID = Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");

    private static TestUsers users;

    @Inject OpenVaults vaults;

    private String sub;
    private PeriodCall browser;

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
        browser = new PeriodCall(new FilingCall(TestUnlock.openNew(users, sub)));
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    /** A new year, the same again, a wrong pack, a broken body, and a year in an address. */
    @Test
    void theYearIsInNoLogAndNoTable() throws Exception {
        String broken = "{\"year\": " + YEAR + ", \"CANARY-field\": " + YEAR + "}";

        String log =
                logOf(() -> {
                    JsonObject made = answer(201, browser.create(YEAR, ReadingPack.ID));
                    assertRefused(409, "state_conflict", browser.create(YEAR, ReadingPack.ID));
                    assertRefused(422, "year_not_supported", browser.create(YEAR, "CANARY-pack"));
                    UUID key = UUID.randomUUID();
                    assertRefused(400, "malformed_request", browser.create(key, broken));
                    assertRefused(400, "malformed_request", browser.getAll("?year=" + YEAR));
                    assertEquals(made, answer(200, browser.get(made.getString("id"))));
                    return browser.all().size() == 1;
                });

        assertTrue(log.contains("/api/periods/{periodId}"), log);
        assertFalse(isInALine(YEAR, log), log);
        assertFalse(log.contains("CANARY-"), log);
        assertFalse(log.contains(sub), log);
        assertFalse(isStored(YEAR, AllRows.text()));
    }

    /** The planted faults: a year that nobody locked, a column with a year and a log line. */
    @Test
    void aReadableYearIsFound() throws Exception {
        byte[] frame =
                new PeriodFormat()
                        .write(new PeriodContentV1(PLANTED_YEAR, ReadingPack.ID, List.of()));
        // The database wants the number of the format in the first byte.
        byte[] readable = ByteBuffer.allocate(frame.length + 1).put((byte) 1).put(frame).array();

        users.asUser(
                sub,
                tx -> {
                    TestPeriods.add(tx);
                    return tx.update(
                            "UPDATE vault.period SET locked_content = ?",
                            statement -> statement.setBytes(1, readable));
                });

        assertTrue(isStored(PLANTED_YEAR, AllRows.text()));
        assertTrue(isStored(PLANTED_YEAR, "<year>" + PLANTED_YEAR + "</year>"));
        assertTrue(isInALine(PLANTED_YEAR, "GET /api/periods?year=" + PLANTED_YEAR));
        assertFalse(isInALine(PLANTED_YEAR, "TEST-" + new UUID(0x2088_2088_2088L, 0L)));
    }

    private static boolean isInALine(int year, String log) {
        String withoutIds = ID.matcher(log).replaceAll("");
        return Pattern.compile("(?<![0-9])" + year + "(?![0-9])").matcher(withoutIds).find();
    }

    /** As a value of a column, or in the bytes of a content. */
    private static boolean isStored(int year, String tables) {
        return tables.contains(">" + year + "<") || StoredText.isIn(tables, "\"year\":" + year);
    }

    private static String logOf(Callable<Boolean> work) {
        return LogLines.ofRequests(
                        () -> {
                            try {
                                assertTrue(work.call());
                            } catch (Exception e) {
                                throw new IllegalStateException(e);
                            }
                        })
                .toString();
    }
}
