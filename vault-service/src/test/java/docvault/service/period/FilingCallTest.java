package docvault.service.period;

import static docvault.service.period.FilingCall.answer;
import static docvault.service.period.FilingCall.assertRefused;
import static docvault.service.period.FilingCall.money;
import static docvault.service.period.FilingCall.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.OwnEntry;
import docvault.service.account.TestUsers;
import docvault.service.content.TestFrozenFiling;
import docvault.service.db.AllRows;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.pack.ReadingPack;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The return of a period with a real login, an open vault and the real database. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-80", "NFR-14"})
class FilingCallTest {

    /** The largest amount of the form. No other text of a log line looks like it. */
    private static final String AMOUNT = "999999999999.99";

    private static final String FILINGS = "SELECT f::text FROM vault.filing f ORDER BY id";
    private static final String FROZEN = "SELECT f::text FROM vault.frozen_filing f ORDER BY id";
    private static final String REQUEST_KEYS = "SELECT record_id::text FROM vault.idempotency_key";
    private static final String DATA_KEYS =
            """
            SELECT version::text FROM vault.data_key
             WHERE record_type = 'filing' ORDER BY version
            """;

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

    @Test
    void aNewReturnIsADraftWithoutEntries() throws Exception {
        PeriodId period = users.asUser(sub, TestPeriods::add);

        JsonObject made = answer(201, browser.create(period, UUID.randomUUID()));

        assertEquals(period.value().toString(), made.getString("periodId"));
        assertEquals(1, made.getInteger("version"));
        assertEquals("DRAFT", made.getString("state"));
        assertEquals("TEST-1", made.getString("packVersion"));
        assertEquals(new JsonArray(), made.getJsonArray("entries"));
        assertEquals(new JsonArray(), made.getJsonArray("frozen"));
        assertEquals(made, read(idOf(made)));
        assertEquals(List.of("1"), rows(DATA_KEYS));
    }

    @Test
    void theSameKeyTwiceMakesOneReturn() throws Exception {
        PeriodId period = users.asUser(sub, TestPeriods::add);
        UUID key = UUID.randomUUID();
        JsonObject first = answer(201, browser.create(period, key));
        JsonObject changed =
                answer(200, browser.set(idOf(first), 1, money(ReadingPack.OWN_AMOUNT, "0.01")));

        assertEquals(changed, answer(201, browser.create(period, key)));
        assertEquals(1, rows(FILINGS).size());
        assertEquals(List.of(first.getString("id")), rows(REQUEST_KEYS));
    }

    @Test
    void aPeriodHasOneReturn() throws Exception {
        PeriodId period = users.asUser(sub, TestPeriods::add);
        answer(201, browser.create(period, UUID.randomUUID()));
        List<String> before = rows(FILINGS);

        assertRefused(409, "state_conflict", browser.create(period, UUID.randomUUID()));

        assertEquals(before, rows(FILINGS));
        assertEquals(List.of("1"), rows(DATA_KEYS));
        assertEquals(1, rows(REQUEST_KEYS).size());
    }

    /** A year without rules for a return, and a pack that is not enabled now. */
    @ParameterizedTest
    @CsvSource({"1971, TEST-read", "1970, TEST-other"})
    void aYearWithoutRulesHasNoReturn(int year, String packId) throws Exception {
        PeriodId period = users.asUser(sub, tx -> TestPeriods.add(tx, year, packId));

        assertRefused(422, "year_not_supported", browser.create(period, UUID.randomUUID()));

        assertEquals(List.of(), rows(FILINGS));
        assertEquals(List.of(), rows(REQUEST_KEYS));
    }

    @Test
    void ownEntriesAreAddedReplacedAndRemoved() throws Exception {
        UUID id = users.asUser(sub, TestPeriods::addFiling).value();
        JsonObject amount = money(ReadingPack.OWN_AMOUNT, "0.01").put("note", "TEST-a\nTEST-b");
        JsonObject text = text(ReadingPack.OWN_TEXT, "TEST-text");

        JsonObject both = answer(200, browser.set(id, 1, amount, text));
        assertEquals(new JsonArray().add(amount).add(text), both.getJsonArray("entries"));

        JsonObject other = money(ReadingPack.OWN_AMOUNT, "0.00");
        JsonObject replaced = answer(200, browser.set(id, 2, other));
        assertEquals(new JsonArray().add(other).add(text), replaced.getJsonArray("entries"));

        JsonObject removed = answer(200, browser.change(id, remove(3, ReadingPack.OWN_AMOUNT)));
        assertEquals(new JsonArray().add(text), removed.getJsonArray("entries"));
        assertEquals(4, removed.getInteger("version"));
        assertEquals(removed, read(id));
        assertEquals(List.of("4"), rows(DATA_KEYS), "the keys of old versions are gone");
    }

    @Test
    void anotherVersionIsAConflictAndChangesNothing() throws Exception {
        UUID id = users.asUser(sub, TestPeriods::addFiling).value();
        JsonObject entry = money(ReadingPack.OWN_AMOUNT, "0.01");
        JsonObject now = answer(200, browser.set(id, 1, entry));
        List<String> before = rows(FILINGS);

        for (int version : new int[] {-1, 0, 1, 3}) {
            JsonObject other = money(ReadingPack.OWN_AMOUNT, "0.00");
            assertRefused(409, "version_conflict", browser.set(id, version, other));
        }

        assertEquals(before, rows(FILINGS));
        assertEquals(now, read(id));
    }

    /** The return can change after the freeze, but its frozen copy stays bit by bit. */
    @Test
    void aFrozenCopyStaysAsItIs() throws Exception {
        String fingerprint = "0".repeat(64);
        FilingContentV1 content =
                new FilingContentV1("TEST-1", List.of(), Optional.of(fingerprint));
        FilingId id = users.asUser(sub, tx -> TestPeriods.addFiling(tx, content));
        FrozenFilingId copy = users.asUser(sub, tx -> TestPeriods.addFrozenCopy(tx, id));
        List<String> before = rows(FROZEN);

        JsonObject changed =
                answer(200, browser.set(id.value(), 1, money(ReadingPack.OWN_AMOUNT, "0.01")));

        assertEquals(before, rows(FROZEN));
        JsonObject listed = changed.getJsonArray("frozen").getJsonObject(0);
        assertEquals(copy.value().toString(), listed.getString("id"));
        assertEquals(TestFrozenFiling.CONTENT.filedOn().toString(), listed.getString("filedOn"));
        assertRefused(404, "not_found", browser.get(copy.value()));
        assertRefused(404, "not_found", browser.change(copy.value(), remove(1, "TEST-a")));
    }

    @Test
    void anEntryThatThePackDroppedStaysUntilItIsRemoved() throws Exception {
        OwnEntry old =
                new OwnEntry(
                        "TEST-read.own.old",
                        Optional.empty(),
                        Optional.of("TEST-old"),
                        Optional.empty());
        FilingContentV1 content = new FilingContentV1("TEST-0", List.of(old), Optional.empty());
        UUID id = users.asUser(sub, tx -> TestPeriods.addFiling(tx, content)).value();
        JsonObject text = text(old.fieldId(), "TEST-old");

        assertEquals(new JsonArray().add(text), read(id).getJsonArray("entries"));
        assertRefused(400, "invalid_field", browser.set(id, 1, text));

        JsonObject removed = answer(200, browser.change(id, remove(1, old.fieldId())));
        assertEquals(new JsonArray(), removed.getJsonArray("entries"));
        assertEquals("TEST-0", removed.getString("packVersion"));
    }

    @Test
    void anUnknownReturnIsNotThereAndALockedVaultSaysNothing() throws Exception {
        UUID id = users.asUser(sub, TestPeriods::addFiling).value();
        assertRefused(404, "not_found", browser.get(UUID.randomUUID()));
        PeriodId unknown = new PeriodId(UUID.randomUUID());
        assertRefused(404, "not_found", browser.create(unknown, UUID.randomUUID()));

        TestUnlock.forget(browser.browser());

        assertRefused(423, "vault_locked", browser.get(id));
        assertRefused(423, "vault_locked", browser.change(id, remove(1, "TEST-a")));
    }

    /**
     * T-CAN-01: a good request, one with a wrong entry, one with an old version and a broken one.
     */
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
        String tables = AllRows.text();
        for (String secret : List.of("CANARY-", AMOUNT, sub)) {
            assertFalse(log.contains(secret), log);
        }
        assertFalse(tables.contains(AMOUNT));
        assertFalse(tables.contains("CANARY-note"));
        assertFalse(tables.contains("CANARY-text"));
        assertNotEquals("", tables);
    }

    private static String logOf(Callable<Boolean> work) {
        return LogLines.of(
                        () -> {
                            try {
                                work.call();
                            } catch (Exception e) {
                                throw new IllegalStateException(e);
                            }
                        })
                .toString();
    }

    private static String remove(int version, String fieldId) {
        return new JsonObject()
                .put("version", version)
                .put("remove", new JsonArray().add(fieldId))
                .encode();
    }

    private static UUID idOf(JsonObject filing) {
        return UUID.fromString(filing.getString("id"));
    }

    private JsonObject read(UUID id) throws Exception {
        HttpResponse<String> answer = browser.get(id);
        return answer(200, answer);
    }

    private List<String> rows(String sql) {
        return users.asUser(sub, tx -> tx.list(sql, Binder.NONE, row -> row.getString(1)));
    }
}
