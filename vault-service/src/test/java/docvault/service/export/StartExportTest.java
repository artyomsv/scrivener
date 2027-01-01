package docvault.service.export;

import static docvault.service.export.ExportCall.assertRefused;
import static docvault.service.export.ExportCall.idOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentRows;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.UploadRows;
import docvault.service.log.LogLines;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.vault.CheckPurpose;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * T-DOC-19, POST /api/exports: what is in the plan, and where it is not (docs/spec/05, section
 * 18.1).
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-09", "NFR-14"})
class StartExportTest {

    private static final String BROKEN =
            """
            UPDATE vault.upload
               SET locked_content = set_byte(locked_content, 20, get_byte(locked_content, 20) # 1)
             WHERE id = ?
            """;

    private static TestUsers users;

    @Inject OpenVaults vaults;
    @Inject ExportPlans plans;
    @Inject TestStorage storage;

    private TestFlag flag;
    private String sub;
    private ExportCall browser;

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
        flag = TestFlag.on(Features.EXPORT);
        sub = users.add();
        browser = new ExportCall(TestUnlock.openNew(users, sub));
    }

    @AfterEach
    void closeTheVaults() {
        flag.close();
        TestPlaces.free(vaults);
    }

    @Test
    void thePlanHasEachOriginalOnceAndTheAnswerOnlyNumbers() throws Exception {
        List<UUID> given = new ArrayList<>();
        // Each state but these two, also one that somebody adds later.
        EnumSet<ReadingState> notGiven = EnumSet.of(ReadingState.RECEIVING, ReadingState.BLOCKED);
        for (ReadingState state : EnumSet.complementOf(notGiven)) {
            given.add(upload(sub, state));
        }
        upload(sub, ReadingState.BLOCKED);
        users.asUser(sub, UploadRows::announce);
        Instant before = Instant.now();

        JsonObject export = browser.started();

        assertEquals(Set.of("id", "parts", "endsAt"), export.fieldNames());
        assertEquals(onePart(5), export.getJsonArray("parts"));
        Duration life = Duration.between(before, export.getInstant("endsAt"));
        assertTrue(life.compareTo(Duration.ofHours(4).minusSeconds(1)) >= 0, life::toString);
        assertTrue(life.compareTo(Duration.ofHours(4).plusMinutes(1)) < 0, life::toString);
        assertEquals(given, uploadsOf(sub, idOf(export)));
        ExportPlan plan = plans.find(sub, idOf(export)).orElseThrow();
        assertEquals(
                List.of("1 1 9", "2 1 9", "3 1 9", "4 1 9", "5 1 9"),
                plan.parts().getFirst().originals().stream()
                        .map(one -> one.number() + " " + one.version() + " " + one.bytes())
                        .toList());
    }

    @Test
    void anEmptyVaultGivesPartOneForTheTables() throws Exception {
        assertEquals(onePart(0), browser.started().getJsonArray("parts"));
    }

    /** Its content is lost, but the person must still get all others. */
    @Test
    void aDamagedUploadStopsNoExport() throws Exception {
        UUID damaged = upload(sub, ReadingState.READ);
        UUID whole = upload(sub, ReadingState.READ);
        int changed =
                users.asUser(
                        sub, tx -> tx.update(BROKEN, statement -> statement.setObject(1, damaged)));
        assertEquals(1, changed);

        assertEquals(List.of(whole), uploadsOf(sub, idOf(browser.started())));
    }

    /** T-ISO-02. */
    @Test
    void thePlanOfUserBHoldsNothingOfUserA() throws Exception {
        UUID uploadOfA = upload(sub, ReadingState.READ);
        String b = users.add();
        ExportCall browserOfB = new ExportCall(TestUnlock.openNew(users, b));
        UUID uploadOfB = upload(b, ReadingState.READ);

        ExportId ofA = idOf(browser.started());
        ExportId ofB = idOf(browserOfB.started());

        assertEquals(List.of(uploadOfA), uploadsOf(sub, ofA));
        assertEquals(List.of(uploadOfB), uploadsOf(b, ofB));
        assertFalse(plans.find(b, ofA).isPresent(), "B knows the ID of the export of A");
        assertFalse(plans.find(sub, ofB).isPresent(), "A knows the ID of the export of B");
    }

    /** What the database and the log have after an export. */
    @Test
    void noTableAndNoLogHoldsThePlan() throws Exception {
        UUID upload = upload(sub, ReadingState.READ);
        String check = browser.passed(CheckPurpose.EXPORT);
        List<JsonObject> exports = new ArrayList<>();

        List<JsonObject> log =
                LogLines.ofRequests(() -> {
                    try {
                        exports.add(new JsonObject(browser.start(check).body()));
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                });

        String id = exports.getFirst().getString("id");
        assertTrue(plans.find(sub, new ExportId(UUID.fromString(id))).isPresent());
        assertTrue(AllRows.text().contains(upload.toString()), "the tables can be searched");
        assertFalse(AllRows.text().contains(id), "the ID of the export is in a table");
        assertTrue(log.toString().contains(ExportCall.PATH), log::toString);
        for (String secret : List.of(id, upload.toString(), check, sub, "TEST-letter")) {
            assertFalse(log.toString().contains(secret), log::toString);
        }
    }

    @Test
    void aLockedVaultGivesNoExport() throws Exception {
        String check = browser.passed(CheckPurpose.EXPORT);
        browser.lock("THIS");

        assertRefused(423, "vault_locked", browser.start(check));
        assertEquals(List.of(), ExportRows.lines(users, sub));
    }

    @Test
    void withoutTheFlagThereIsNoExport() throws Exception {
        String check = browser.passed(CheckPurpose.EXPORT);
        flag.close();

        assertRefused(404, "not_found", browser.start(check));
        assertEquals(List.of("EXPORT PASSED"), ExportRows.checks(users, sub));
        assertEquals(List.of(), ExportRows.lines(users, sub));
    }

    private UUID upload(String user, ReadingState state) {
        return users.asUser(user, tx -> DocumentRows.addWithFile(tx, storage.memory, state))
                .upload();
    }

    private List<UUID> uploadsOf(String user, ExportId id) {
        return plans.find(user, id).orElseThrow().parts().stream()
                .flatMap(part -> part.originals().stream())
                .map(original -> original.upload().value())
                .toList();
    }

    /** Each test file has 9 bytes. */
    private static JsonArray onePart(int files) {
        int bytes = files * UploadRows.CONTENT.length();
        return new JsonArray().add(new JsonObject().put("number", 1).put("approxBytes", bytes));
    }
}
