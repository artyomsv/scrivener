package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.ExportedRows;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.pack.ReadingPack;
import docvault.service.period.TestPeriods;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * T-DOC-21 and T-ISO-02: a damage, another user and a lock around the vault in part 1
 * (docs/spec/05, section 18.2).
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-06", "FR-09", "NFR-14", "NFR-62"})
class ExportVaultFaultTest extends VaultWork {

    /** The persons go with it. The document still knows the ID of one. */
    @Test
    void aDamagedVaultHidesNoYearAndNoKey() throws Exception {
        Home home = home(sub, "TEST-own");
        Ids read =
                users.asUser(
                        sub,
                        tx ->
                                ExportedRows.addRead(
                                        tx, storage.memory, ReadingPack.LETTER, home.first()));
        change(BROKEN.formatted("vault"), home.vault());

        TestZip zip = loaded(planned(read));

        JsonObject file = vaultOf(zip);
        assertEquals(unopened(home.vault(), "record_content_damaged"), file.getJsonObject("vault"));
        assertEquals(
                new JsonArray().add(unopened(home.first(), "record_content_damaged")),
                file.getJsonArray("persons"));
        assertEquals(1970, byId(file.getJsonArray("years"), home.year()).getInteger("year"));
        assertEquals("TEST-own-key", byId(file.getJsonArray("keys"), home.key()).getString("name"));
        assertEquals(1, file.getJsonArray("newerValues").size());
        assertEquals(
                List.of(home.vault().toString(), home.first().toString()),
                CsvRows.of(zip.text(VaultTable.PATH)).stream()
                        .filter(row -> row.get("problem").equals("record_content_damaged"))
                        .map(row -> row.get("record"))
                        .toList());
        assertUnopened(1, zip);
    }

    private static JsonObject unopened(UUID id, String problem) {
        return new JsonObject().put("id", id.toString()).put("problem", problem);
    }

    @Test
    void aDamagedYearAndADamagedNameHideNoOther() throws Exception {
        Home home = home(sub, "TEST-own");
        UUID other =
                users.asUser(sub, tx -> TestPeriods.addYear(tx, year(1971, "TEST-other")).value());
        Ids document = small();
        change(BROKEN.formatted("period"), home.year());
        change(BROKEN.formatted("unlock_method"), home.key());
        change(BROKEN.formatted("document"), document.document());

        TestZip zip = loaded(planned(document));

        JsonObject file = vaultOf(zip);
        JsonArray years = file.getJsonArray("years");
        assertEquals(other.toString(), years.getJsonObject(0).getString("id"));
        assertEquals(1971, years.getJsonObject(0).getInteger("year"));
        assertEquals(unopened(home.year(), "record_content_damaged"), years.getJsonObject(1));
        JsonArray keys = file.getJsonArray("keys");
        assertEquals(2, keys.size());
        assertEquals("record_content_damaged", byId(keys, home.key()).getString("problem"));
        assertEquals("RECOVERY_KEY", byId(keys, home.key()).getString("kind"));
        assertEquals(2, file.getJsonArray("persons").size());
        assertEquals("TEST-own-vault", file.getJsonObject("vault").getString("name"));
        assertUnopened(3, zip);
    }

    /** Each one first, so that nothing of the other one stays. */
    @Test
    void theFileHasOnlyTheOwnVault() throws Exception {
        String other = users.add();
        TestBrowser otherBrowser = TestUnlock.openNew(users, other);
        home(sub, "TEST-own");
        home(other, "TEST-other");
        UUID own = planned();
        UUID foreign = TestExports.add(plans, other, List.of());

        TestZip first = loaded(own);
        HttpResponse<byte[]> answer = otherBrowser.download(TestExports.pathOf(foreign, 1));
        assertEquals(200, answer.statusCode());
        TestZip second = TestZip.of(answer.body());
        TestZip again = loaded(own);

        for (TestZip zip : List.of(first, again)) {
            assertOnly("TEST-own", "TEST-other", zip);
        }
        assertOnly("TEST-other", "TEST-own", second);
    }

    /** All content is open before the first byte. So the files after the lock are whole. */
    @Test
    void aLockAfterTheFirstByteLeavesTheFileWhole() throws Exception {
        home(sub, "TEST-own");
        Ids ids = small();
        UUID export = planned(ids);
        manyDocuments(ids);
        try (PartDownload part = waiting(export)) {
            new ExportCall(browser).lock("ALL");

            TestZip zip = TestZip.of(part.rest());

            assertOnly("TEST-own", "TEST-other", zip);
            zip.assertSums();
        }
        assertNothingIsLeft();
    }

    /** Also for a vault, a year and a name that do not open. */
    @Test
    void noLogHoldsAValueOfTheVault() throws Exception {
        Home home = home(sub, "TEST-own");
        List<TestZip> zips = new ArrayList<>();
        List<JsonObject> log =
                LogLines.ofRequests(() -> {
                    try {
                        zips.add(loaded(planned()));
                        change(BROKEN.formatted("vault"), home.vault());
                        change(BROKEN.formatted("period"), home.year());
                        change(BROKEN.formatted("unlock_method"), home.key());
                        zips.add(loaded(planned()));
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                });

        assertOnly("TEST-own", "TEST-other", zips.getFirst());
        assertFalse(log.toString().contains("TEST-own"), log::toString);
        assertFalse(log.toString().contains(home.first().toString()), log::toString);
        for (String event :
                List.of(
                        "vault_content_damaged",
                        "period_content_damaged",
                        "method_content_damaged")) {
            assertEquals(
                    1,
                    log.stream().filter(line -> event.equals(line.getString("event"))).count(),
                    event);
        }
    }
}
