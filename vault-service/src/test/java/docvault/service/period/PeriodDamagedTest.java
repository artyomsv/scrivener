package docvault.service.period;

import static docvault.service.period.FilingCall.answer;
import static docvault.service.period.FilingCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.pack.ReadingPack;
import docvault.service.period.dao.PeriodDao;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.TestUnlock;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.TestVaults;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** One year of a vault that does not open any more. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-33", "NFR-14"})
class PeriodDamagedTest {

    private static final String BROKEN_CONTENT =
            """
            UPDATE vault.period
               SET locked_content = set_byte(locked_content, 20, get_byte(locked_content, 20) # 1)
             WHERE id = '%s'
            """;

    private static final String BROKEN_KEY =
            """
            UPDATE vault.data_key
               SET locked_key = set_byte(locked_key, 20, get_byte(locked_key, 20) # 1)
             WHERE record_id = '%s'
            """;

    private static final String LOST_KEY = "DELETE FROM vault.data_key WHERE record_id = '%s'";

    /** The first byte is the version of the format (docs/spec/01, section 5). */
    private static final String NEWER_CONTENT =
            """
            UPDATE vault.period
               SET locked_content = set_byte(locked_content, 0, 2)
             WHERE id = '%s'
            """;

    private static final String NEWER_KEY =
            """
            UPDATE vault.data_key
               SET locked_key = set_byte(locked_key, 0, 2)
             WHERE record_id = '%s'
            """;

    private static TestUsers users;

    @Inject OpenVaults vaults;
    @Inject LockedRecords records;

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

    @ParameterizedTest
    @ValueSource(strings = {BROKEN_CONTENT, BROKEN_KEY, LOST_KEY})
    void aDamagedYearHidesNoOtherOne(String damage) throws Exception {
        PeriodId damaged = users.asUser(sub, TestPeriods::add);
        JsonObject whole = answer(201, browser.create(1971, ReadingPack.ID));
        change(damage, damaged);

        List<JsonObject> seen = new ArrayList<>();
        List<JsonObject> log = LogLines.ofRequests(() -> seen.addAll(years()));

        String id = damaged.value().toString();
        JsonObject marked =
                new JsonObject().put("id", id).put("version", 1).put("contentDamaged", true);
        assertEquals(List.of(whole, marked), seen);
        List<String> named =
                log.stream()
                        .filter(line -> "period_content_damaged".equals(line.getString("event")))
                        .map(line -> line.getString("periodId"))
                        .toList();
        assertEquals(List.of(id), named);
        assertRefused(500, "internal_error", browser.get(id));
        assertEquals(whole, answer(200, browser.get(whole.getString("id"))));
    }

    /** Also the damaged year itself: nobody can know that it is this one. */
    @Test
    void aDamagedYearRefusesNoNewOne() throws Exception {
        PeriodId damaged = users.asUser(sub, TestPeriods::add);
        change(BROKEN_CONTENT, damaged);

        answer(201, browser.create(1971, ReadingPack.ID));
        answer(201, browser.create(ReadingPack.RETURN_YEAR, ReadingPack.ID));
        assertRefused(
                409, "state_conflict", browser.create(ReadingPack.RETURN_YEAR, ReadingPack.ID));

        // The repair. The same change again gives the old bytes.
        change(BROKEN_CONTENT, damaged);
        assertEquals(
                List.of(1971, 1970, 1970),
                years().stream().map(year -> year.getInteger("year")).toList());
        assertRefused(
                409, "state_conflict", browser.create(ReadingPack.RETURN_YEAR, ReadingPack.ID));
    }

    /** After a step back to an older build. The year is whole, so nobody may add it again. */
    @ParameterizedTest
    @ValueSource(strings = {NEWER_CONTENT, NEWER_KEY})
    void aNewerFormatIsNoDamage(String newer) throws Exception {
        PeriodId period = users.asUser(sub, TestPeriods::add);
        change(newer, period);

        List<JsonObject> log = LogLines.ofRequests(this::readRefused);

        assertEquals(
                List.of("period " + period.value()),
                log.stream()
                        .filter(line -> "record_format_unknown".equals(line.getString("event")))
                        .map(line ->
                                line.getString("recordType") + " " + line.getString("periodId"))
                        .toList());
        assertRefused(
                500, "internal_error", browser.create(ReadingPack.RETURN_YEAR, ReadingPack.ID));
    }

    /** A key of a newer epoch does not open here, but nothing is damaged. */
    @Test
    void aNewKeyOfTheVaultIsNoDamage() {
        VaultId vault = users.asUser(sub, tx -> TestVaults.mine(tx).id());
        users.asUser(sub, TestPeriods::add);

        Refusal refusal =
                assertThrows(
                        Refusal.class,
                        () ->
                                vaults.withVault(
                                        vault,
                                        (tx, ref, open) -> {
                                            PeriodTogetherTest.changeTheKey(tx);
                                            return records.openIfWhole(
                                                    open,
                                                    new PeriodFormat(),
                                                    new PeriodDao().all(tx, ref).getFirst());
                                        }));

        assertEquals(ErrorCode.VAULT_LOCKED, refusal.code());
    }

    private void change(String sql, PeriodId id) {
        String statement = sql.formatted(id.value());
        int changed = users.asUser(sub, tx -> tx.update(statement, Binder.NONE));
        assertEquals(1, changed);
    }

    private void readRefused() {
        try {
            assertRefused(500, "internal_error", browser.getAll(""));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private List<JsonObject> years() {
        try {
            return browser.all().stream().map(JsonObject.class::cast).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
