package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.fromOurPage;
import static docvault.service.vault.VaultCall.made;
import static docvault.service.vault.VaultCall.postTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.UnlockMethodDao;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Damaged labels, a fault while one is written, and the numbers of the recovery keys. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-04", "NFR-01"})
class MethodContentTest {

    private static final String PATH = "/api/vault/methods";

    private static final MethodKind CODE = MethodKind.VAULT_CODE;
    private static final MethodKind PAPER = MethodKind.RECOVERY_KEY;

    private static final String ROWS =
            """
            SELECT concat_ws(' ', m.kind, encode(m.locked_content, 'hex'), k.version,
                             encode(k.locked_key, 'hex'))
              FROM vault.unlock_method m
              LEFT JOIN vault.data_key k ON k.record_id = m.id
             ORDER BY m.kind
            """;

    private static final String BROKEN_CONTENT =
            """
            UPDATE vault.unlock_method
               SET locked_content = set_byte(locked_content, 20, get_byte(locked_content, 20) # 1)
             WHERE kind = '%s'
            """;

    private static final String LOST_KEY =
            """
            DELETE FROM vault.data_key
             WHERE record_id = (SELECT id FROM vault.unlock_method WHERE kind = '%s')
            """;

    /** The data key is there, but the vault key does not open it. */
    private static final String BROKEN_KEY =
            """
            UPDATE vault.data_key
               SET locked_key = set_byte(locked_key, 20, get_byte(locked_key, 20) # 1)
             WHERE record_id = (SELECT id FROM vault.unlock_method WHERE kind = '%s')
            """;

    private static UnlockUsers users;

    @Inject OpenVaults vaults;
    @Inject MethodLabels labels;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    /** Both vaults are open, so only the user decides what comes. */
    @Test
    void anOpenVaultShowsNoLabelOfAnotherUser() throws Exception {
        User a = openVault();
        User b = openVault();
        changed(change(a, idOf(a, CODE), "CANARY-of-a"));

        JsonObject seen = VaultCall.read(b.browser.browser());

        assertEquals("OPEN", b.browser.browser().me().getString("appState"));
        assertFalse(seen.encode().contains("CANARY-"));
        assertFalse(methodOf(b, CODE).containsKey("label"));
        assertEquals("CANARY-of-a", methodOf(a, CODE).getString("label"));
    }

    @ParameterizedTest
    @ValueSource(strings = {BROKEN_CONTENT, BROKEN_KEY, LOST_KEY})
    void aDamagedLabelIsNamedUntilItIsWrittenAgain(String damage) throws Exception {
        for (MethodKind damaged : MethodKind.values()) {
            User user = openVault();
            MethodKind other = damaged == CODE ? PAPER : CODE;
            String damagedId = idOf(user, damaged);
            String otherId = idOf(user, other);
            changed(change(user, damagedId, "TEST-damaged"));
            changed(change(user, otherId, "TEST-other"));
            JsonObject asBefore = methodOf(user, other);
            user.change(damage.formatted(damaged));

            assertDamaged(user, damaged, damagedId);
            assertEquals(asBefore, methodOf(user, other));
            assertEquals(
                    "TEST-second",
                    changed(change(user, otherId, "TEST-second")).getString("label"));
            changed(change(user, damagedId, "TEST-again"));

            JsonObject again = methodOf(user, damaged);
            assertEquals("TEST-again", again.getString("label"));
            assertFalse(again.containsKey("contentDamaged"));
            assertEquals("TEST-second", methodOf(user, other).getString("label"));
            assertEquals(1, methodOf(user, PAPER).getInteger("keyNumber"));
        }
    }

    /** The page needs the ID for the repair, and must not take the missing number for a 1. */
    private static void assertDamaged(User user, MethodKind kind, String id) {
        List<JsonObject> seen = new ArrayList<>();
        List<JsonObject> log =
                LogLines.ofRequests(() -> UnlockUsers.done(() -> seen.add(methodOf(user, kind))));

        JsonObject method = seen.getFirst();
        assertEquals(id, method.getString("id"));
        assertEquals(true, method.getBoolean("contentDamaged"));
        assertFalse(method.containsKey("label"));
        assertFalse(method.containsKey("keyNumber"));
        List<String> named =
                log.stream()
                        .filter(line -> "method_content_damaged".equals(line.getString("event")))
                        .map(line -> line.getString("methodId"))
                        .toList();
        assertEquals(List.of(id), named);
    }

    /** The next version is too big for its column. By then, the old data key is deleted. */
    @Test
    void aFaultInTheMiddleLeavesTheOldLabel() throws Exception {
        User user = openVault();
        String code = idOf(user, CODE);
        changed(change(user, code, "TEST-first"));
        user.change(
                "UPDATE vault.data_key SET version = 2147483647 WHERE record_id = '" + code + "'");
        List<String> before = user.texts(ROWS);

        assertRefused(500, "internal_error", change(user, code, "TEST-second"));

        assertEquals(before, user.texts(ROWS));
    }

    /**
     * The old key got no number when it was made. The label that comes later does not change it.
     */
    @Test
    void ofTwoRecoveryKeysTheOldOneStaysNumberOne() throws Exception {
        User user = openVault();
        String old = idOf(user, PAPER);
        assertEquals(Optional.of(2), nextNumber(user));
        String next = UUID.randomUUID().toString();
        user.change(
                """
                INSERT INTO vault.unlock_method (id, vault_id, kind)
                SELECT '%s', id, 'RECOVERY_KEY' FROM vault.vault
                """
                        .formatted(next));
        assertEquals(Optional.of(2), nextNumber(user));
        writeNumber(user, next, 2);

        assertEquals(1, changed(change(user, old, "TEST-old")).getInteger("keyNumber"));
        assertEquals(2, changed(change(user, next, "TEST-next")).getInteger("keyNumber"));
        user.change("DELETE FROM vault.data_key WHERE record_id = '" + old + "'");
        assertEquals(1, changed(change(user, old, "TEST-again")).getInteger("keyNumber"));

        // Nobody has printed the new one yet, so the key after it takes its number.
        assertEquals(Optional.of(2), nextNumber(user));
    }

    @Test
    void aNewRecoveryKeyHasItsNumberWithoutALabel() throws Exception {
        User user = users.addWithNewVault();
        String code = user.browser.addMethod(CODE);
        assertEquals(200, user.browser.enrol(CODE, code, TestKeys.CODE_KEY).statusCode());

        JsonObject first = made(post(user, new JsonObject().put("kind", PAPER.name())));

        assertEquals(1, first.getInteger("keyNumber"));
        assertFalse(first.containsKey("label"));
        assertEquals(first, methodOf(user, PAPER));

        JsonObject next =
                new JsonObject().put("kind", PAPER.name()).put("replaces", first.getString("id"));
        List<String> before = user.texts(ROWS);
        assertEquals(204, user.browser.lock().statusCode());
        assertRefused(423, "vault_locked", post(user, next));
        assertEquals(before, user.texts(ROWS));
    }

    /** The first answer can be lost. The browser needs the ID to go on with the set-up. */
    @ParameterizedTest
    @ValueSource(strings = {BROKEN_CONTENT, BROKEN_KEY, LOST_KEY})
    void aRepeatedRequestNamesTheDamage(String damage) throws Exception {
        User user = users.addWithNewVault();
        String code = user.browser.addMethod(CODE);
        assertEquals(200, user.browser.enrol(CODE, code, TestKeys.CODE_KEY).statusCode());
        String body = new JsonObject().put("kind", PAPER.name()).encode();
        String key = UUID.randomUUID().toString();
        JsonObject first = made(postTo(user.browser.browser(), PATH, body, key));
        user.change(damage.formatted(PAPER));

        JsonObject second = made(postTo(user.browser.browser(), PATH, body, key));

        assertEquals(first.getString("id"), second.getString("id"));
        assertEquals(true, second.getBoolean("contentDamaged"));
        assertFalse(second.containsKey("keyNumber"));
    }

    /** Its number cannot be read, so the counter of the vault goes on. */
    @ParameterizedTest
    @ValueSource(strings = {BROKEN_CONTENT, BROKEN_KEY, LOST_KEY})
    void aDamagedRecoveryKeyCanBeReplaced(String damage) throws Exception {
        ReplaceCall call = ReplaceCall.setUp(users);
        call.user().change(damage.formatted(PAPER));

        JsonObject second = made(call.replace(call.check(CheckPurpose.REPLACE_RECOVERY_KEY)));
        assertEquals(2, second.getInteger("keyNumber"));

        call.user().change(damage.formatted(PAPER));
        JsonObject third = made(call.add(PAPER, second.getString("id"), null));
        assertEquals(3, third.getInteger("keyNumber"));
    }

    /** Nobody has made a newer key, so the counter of the vault is its number. */
    @Test
    void theRepairedNewestKeyHasItsOldNumber() throws Exception {
        ReplaceCall call = ReplaceCall.setUp(users);
        String second =
                made(call.replace(call.check(CheckPurpose.REPLACE_RECOVERY_KEY))).getString("id");
        call.user().change(BROKEN_KEY.formatted(PAPER));

        JsonObject repaired = changed(change(call.user(), second, "TEST-again"));

        assertEquals(2, repaired.getInteger("keyNumber"));
    }

    /** The label of the code has nothing to do with the number of a paper. */
    @Test
    void aBrokenLabelOfTheCodeStopsNoNewRecoveryKey() throws Exception {
        ReplaceCall call = ReplaceCall.setUp(users);
        String second =
                made(call.replace(call.check(CheckPurpose.REPLACE_RECOVERY_KEY))).getString("id");
        call.user().change(BROKEN_KEY.formatted(CODE));

        assertEquals(2, made(call.add(PAPER, second, null)).getInteger("keyNumber"));
    }

    /** A closed vault made the first key and stored no number. Nobody has its paper. */
    @Test
    void theKeyAfterAnUnprintedFirstOneIsAlsoNumberOne() throws Exception {
        User user = users.addWithNewVault();
        String code = user.browser.addMethod(CODE);
        ReplaceCall.assertDone(user.browser.enrol(CODE, code, TestKeys.CODE_KEY));
        ReplaceCall.assertDone(user.browser.test(CODE, code, TestKeys.CODE_KEY));
        assertEquals(204, user.browser.lock().statusCode());
        JsonObject first = made(post(user, new JsonObject().put("kind", PAPER.name())));
        assertFalse(first.containsKey("keyNumber"));
        ReplaceCall.assertDone(user.browser.keepCookie(user.unlock()));

        JsonObject body =
                new JsonObject().put("kind", PAPER.name()).put("replaces", first.getString("id"));
        assertEquals(1, made(post(user, body)).getInteger("keyNumber"));
    }

    private Optional<Integer> nextNumber(User user) {
        return vaults.withVault(
                user.vault().id(),
                (tx, vault, open) ->
                        labels.nextNumber(
                                tx, vault, open, PAPER, new UnlockMethodDao().all(tx, vault)));
    }

    private void writeNumber(User user, String method, int number) {
        vaults.withVault(
                user.vault().id(),
                (tx, vault, open) ->
                        labels.write(
                                tx,
                                vault,
                                open,
                                new MethodId(UUID.fromString(method)),
                                Optional.empty(),
                                Optional.of(number)));
    }

    private static User openVault() throws Exception {
        User user = users.add();
        assertEquals(200, user.browser.keepCookie(user.unlock()).statusCode());
        return user;
    }

    private static HttpResponse<String> post(User user, JsonObject body) throws Exception {
        return postTo(user.browser.browser(), PATH, body.encode(), UUID.randomUUID().toString());
    }

    private static HttpResponse<String> change(User user, String id, String label)
            throws Exception {
        return user.browser
                .browser()
                .send(
                        "PATCH",
                        PATH + "/" + id,
                        new JsonObject().put("label", label).encode(),
                        fromOurPage().toArray(String[]::new));
    }

    private static JsonObject changed(HttpResponse<String> answer) {
        assertEquals(200, answer.statusCode(), answer::body);
        return new JsonObject(answer.body());
    }

    private static String idOf(User user, MethodKind kind) throws Exception {
        return methodOf(user, kind).getString("id");
    }

    private static JsonObject methodOf(User user, MethodKind kind) throws Exception {
        return VaultCall.read(user.browser.browser()).getJsonArray("methods").stream()
                .map(JsonObject.class::cast)
                .filter(method -> kind.name().equals(method.getString("kind")))
                .findFirst()
                .orElseThrow();
    }
}
