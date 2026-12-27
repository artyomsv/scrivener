package docvault.service.period;

import static docvault.service.period.FilingCall.answer;
import static docvault.service.period.FilingCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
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
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The years of a vault with a real login, an open vault and the real database. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-33", "NFR-14"})
class PeriodCallTest {

    /** Years, their data keys and the request keys. */
    private static final String STORED =
            """
            SELECT concat_ws(' ', (SELECT count(*) FROM vault.period),
                             (SELECT count(*) FROM vault.data_key
                               WHERE record_type = 'period'),
                             (SELECT count(*) FROM vault.idempotency_key))
            """;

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

    /** The page shows a dash for the counts, because nobody counts yet. */
    @Test
    void aNewYearHasNoReturnAndNoCounts() throws Exception {
        JsonObject made = answer(201, browser.create(1970, ReadingPack.ID));

        JsonObject expected =
                new JsonObject()
                        .put("id", made.getString("id"))
                        .put("version", 1)
                        .put("year", 1970)
                        .put("packId", ReadingPack.ID)
                        .put("support", "FULL");
        assertEquals(expected, made);
        assertEquals(made, answer(200, browser.get(made.getString("id"))));
        assertEquals(new JsonArray().add(made), browser.all());
        assertEquals("1 1 1", stored());
    }

    @Test
    void theNewestYearIsTheFirst() throws Exception {
        assertEquals(new JsonArray(), browser.all());
        for (int year : List.of(1971, 1973, 1970, 1972)) {
            answer(201, browser.create(year, ReadingPack.ID));
        }

        List<Integer> years =
                browser.all().stream().map(item -> ((JsonObject) item).getInteger("year")).toList();

        assertEquals(List.of(1973, 1972, 1971, 1970), years);
    }

    @Test
    void aYearNamesItsReturn() throws Exception {
        UUID filing = users.asUser(sub, TestPeriods::addFiling).value();

        JsonObject year = browser.all().getJsonObject(0);

        JsonObject expected = new JsonObject().put("id", filing.toString()).put("state", "DRAFT");
        assertEquals(expected, year.getJsonObject("filing"));
        assertEquals(year, answer(200, browser.get(year.getString("id"))));
    }

    /** An archive year, and a year whose pack was enabled once. */
    @ParameterizedTest
    @CsvSource({"1971, TEST-read, ARCHIVE_ONLY", "1970, TEST-other, NOT_SUPPORTED"})
    void theSupportIsWhatThePackSaysNow(int year, String packId, String support) throws Exception {
        PeriodId id = users.asUser(sub, tx -> TestPeriods.add(tx, year, packId));

        JsonObject read = answer(200, browser.get(id.value().toString()));

        assertEquals(support, read.getString("support"));
        assertEquals(packId, read.getString("packId"));
    }

    /** Also with another pack: the year of a period that nobody can use now is taken too. */
    @Test
    void aYearIsThereOnlyOnce() throws Exception {
        users.asUser(sub, tx -> TestPeriods.add(tx, 1971, "TEST-other"));
        answer(201, browser.create(1970, ReadingPack.ID));

        assertRefused(409, "state_conflict", browser.create(1970, ReadingPack.ID));
        assertRefused(409, "state_conflict", browser.create(1971, ReadingPack.ID));

        assertEquals("2 2 1", stored());
    }

    /** The same year and the same key, so only the person makes the difference. */
    @Test
    void eachPersonGetsTheOwnYear() throws Exception {
        PeriodCall browserOfOther =
                new PeriodCall(new FilingCall(TestUnlock.openNew(users, users.add())));
        UUID key = UUID.randomUUID();
        String body = PeriodCall.body(1970, ReadingPack.ID);

        JsonObject own = answer(201, browser.create(key, body));
        JsonObject ofOther = answer(201, browserOfOther.create(key, body));
        JsonObject second = answer(201, browser.create(1971, ReadingPack.ID));

        assertEquals(new JsonArray().add(second).add(own), browser.all());
        assertEquals(new JsonArray().add(ofOther), browserOfOther.all());
    }

    @Test
    void theSameKeyTwiceMakesOneYear() throws Exception {
        UUID key = UUID.randomUUID();
        String body = PeriodCall.body(1970, ReadingPack.ID);
        JsonObject first = answer(201, browser.create(key, body));

        assertEquals(first, answer(201, browser.create(key, body)));
        String other = PeriodCall.body(1971, ReadingPack.ID);
        assertRefused(409, "idempotency_conflict", browser.create(key, other));

        assertEquals("1 1 1", stored());
    }

    /** A year that the pack does not take, and a pack that is not enabled. */
    @ParameterizedTest
    @CsvSource({"1969, TEST-read", "1970, TEST-other"})
    void aYearWithoutSupportIsNotCreated(int year, String packId) throws Exception {
        assertRefused(422, "year_not_supported", browser.create(year, packId));

        assertEquals("0 0 0", stored());
    }

    @ParameterizedTest
    @CsvSource(
            quoteCharacter = '\'',
            value = {
                "'{}', year, required",
                "'{\"year\": 1970}', packId, required",
                "'{\"year\": 1970, \"packId\": \" \"}', packId, required",
                "'{\"year\": 1899, \"packId\": \"TEST-read\"}', year, too_small",
                "'{\"year\": 2101, \"packId\": \"TEST-read\"}', year, too_large"
            })
    void aWrongFieldIsNamed(String body, String field, String code) throws Exception {
        JsonObject refused =
                assertRefused(400, "invalid_field", browser.create(UUID.randomUUID(), body));

        JsonObject fault = refused.getJsonArray("fields").getJsonObject(0);
        assertEquals(field, fault.getString("name"));
        assertEquals(code, fault.getString("code"));
        assertEquals("0 0 0", stored());
    }

    @Test
    void aLongPackIdIsRefused() throws Exception {
        String longest = "x".repeat(200);

        assertRefused(422, "year_not_supported", browser.create(1970, longest));
        assertRefused(400, "invalid_field", browser.create(1970, longest + "x"));
    }

    @Test
    void anUnknownIdIsNotFound() throws Exception {
        assertRefused(404, "not_found", browser.get(UUID.randomUUID().toString()));
    }

    private String stored() {
        return users.asUser(sub, tx -> tx.list(STORED, Binder.NONE, row -> row.getString(1)))
                .getFirst();
    }
}
