package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-ISO-02 for the idempotency keys, and the rules of docs/spec/03, section 5, with a real login
 * and the real database. The lists of T-ISO-02 come with their paths.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("NFR-14")
class CreateOnceTest {

    private static final String BODY = "{\"name\": \"CANARY-name\"}";
    private static final String PART = CreateCall.PATH + "/1";

    private static TestUsers users;

    @Inject OnceProbe probe;

    private String sub;
    private CreateCall user;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new TestUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void logIn() throws Exception {
        sub = users.add();
        user = CreateCall.of(sub);
    }

    @Test
    void theSameRequestGivesTheSameRecordAsItIsNow() throws Exception {
        UUID key = UUID.randomUUID();
        int before = probe.made();
        String id = made(1, user.send(key, BODY));
        users.changeVault(sub, 2);

        assertEquals(id, made(2, user.send(key, BODY)));

        assertEquals(before + 1, probe.made());
        assertEquals(List.of("POST " + CreateCall.PATH + " " + id), users.keysOf(sub));
        users.deleteVault(sub);
        assertRefused(404, "not_found", user.send(key, BODY));
    }

    @Test
    void anotherBodyPathOrMethodIsAConflict() throws Exception {
        UUID key = UUID.randomUUID();
        String id = made(1, user.send(key, BODY));

        assertRefused(409, "idempotency_conflict", user.send(key, BODY + " "));
        assertRefused(409, "idempotency_conflict", user.send(key, "{\"name\": \"CANARY-2\"}"));
        assertRefused(409, "idempotency_conflict", user.sendTo(PART, key.toString(), ""));
        assertEquals(id, made(1, user.send(key, BODY)));
    }

    /** The path and the bytes count here too, and the status is the first one again. */
    @Test
    void aMethodWithoutABodyHasTheSameRules() throws Exception {
        String key = UUID.randomUUID().toString();
        HttpResponse<String> first = user.sendTo(PART, key, "");

        assertEquals(202, first.statusCode(), first::body);
        HttpResponse<String> second = user.sendTo(PART, key, "");
        assertEquals(202, second.statusCode(), second::body);
        assertEquals(first.body(), second.body());
        assertRefused(409, "idempotency_conflict", user.sendTo(PART, key, "TEST-body"));
        assertRefused(409, "idempotency_conflict", user.sendTo(CreateCall.PATH + "/2", key, ""));
        assertTrue(users.keysOf(sub).getFirst().startsWith("POST " + CreateCall.PATH + "/{part} "));
    }

    /** Nothing of a refused request stays, so the same key works again, also with another body. */
    @Test
    void aRefusedRequestLeavesNoKey() throws Exception {
        UUID key = UUID.randomUUID();
        String refused = "{\"name\": \"" + OnceProbe.REFUSED + "\"}";

        assertRefused(409, "state_conflict", user.send(key, refused));

        assertEquals(List.of(), users.keysOf(sub));
        made(1, user.send(key, BODY));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "CANARY-key",
                "1-1-1-1-1",
                "00000000-0000-4000-8000-000000000000,00000000-0000-4000-8000-000000000000"
            })
    void aKeyInAnotherFormIsRefused(String key) throws Exception {
        assertRefused(400, "malformed_request", user.sendTo(CreateCall.PATH, key, BODY));
        assertEquals(List.of(), users.keysOf(sub));
    }

    @Test
    void noKeyAndTwoKeysAreRefused() throws Exception {
        int before = probe.made();

        assertRefused(400, "malformed_request", user.sendKeys(List.of(), BODY));
        assertRefused(
                400,
                "malformed_request",
                user.sendKeys(
                        List.of(UUID.randomUUID().toString(), UUID.randomUUID().toString()), BODY));

        assertEquals(before, probe.made());
    }

    @Test
    void aForgottenAnnotationMakesNothing() throws Exception {
        int before = probe.made();

        assertRefused(
                500,
                "internal_error",
                user.sendTo(CreateCall.PATH + "/forgotten", UUID.randomUUID().toString(), ""));

        assertEquals(before, probe.made());
    }

    /** B sends the key of A, first with the body of A and then with another one. */
    @Test
    void twoUsersWithTheSameKeyDoNotSeeEachOther() throws Exception {
        UUID key = UUID.randomUUID();
        String idOfA = made(1, user.send(key, BODY));
        users.changeVault(sub, 2);
        String b = users.add();
        CreateCall userB = CreateCall.of(b);

        String idOfB = made(1, userB.send(key, BODY));

        assertNotEquals(idOfA, idOfB);
        assertEquals(idOfB, made(1, userB.send(key, BODY)));
        assertEquals(idOfA, made(2, user.send(key, BODY)));
        assertEquals(1, users.keysOf(b).size());
        CreateCall userC = CreateCall.of(users.add());
        assertNotEquals(idOfA, made(1, userC.send(key, "{\"name\": \"TEST-other\"}")));
    }

    @Test
    void keyAndBodyAreInNoTableAndNoLog() throws Exception {
        UUID key = UUID.randomUUID();
        String digits = key.toString().replace("-", "");

        List<JsonObject> lines =
                LogLines.ofRequests(() -> {
                    made(1, user.sendOrStop(key, BODY));
                    assertRefused(409, "idempotency_conflict", user.sendOrStop(key, "{}"));
                });

        String log = lines.toString();
        assertTrue(log.contains("request_ended"), log);
        String row = users.keyRowOf(sub);
        assertTrue(row.contains("\\x"), row);
        for (String text : List.of(log, row, AllRows.text())) {
            Set<String> found = new HashSet<>();
            Stream.of(key.toString(), digits, "CANARY-").filter(text::contains).forEach(found::add);
            assertEquals(Set.of(), found);
        }
    }

    /** L22. */
    @Test
    void theKeyIsKeptFor24Hours() throws Exception {
        made(1, user.send(UUID.randomUUID(), BODY));

        long seconds = users.secondsOfTheKeyOf(sub);

        assertTrue(seconds > 23 * 3_600 && seconds <= 24 * 3_600, () -> seconds + " s");
    }

    /** The ID of the record, after a check of the whole answer. */
    static String made(int version, HttpResponse<String> response) {
        assertEquals(201, response.statusCode(), response::body);
        JsonObject body = new JsonObject(response.body());
        assertEquals(version, body.getInteger("version"));
        return body.getString("id");
    }

    private static void assertRefused(int status, String code, HttpResponse<String> response) {
        assertEquals(status, response.statusCode(), response::body);
        assertEquals(code, new JsonObject(response.body()).getString("code"));
        assertFalse(response.body().contains("CANARY-"), response::body);
    }
}
