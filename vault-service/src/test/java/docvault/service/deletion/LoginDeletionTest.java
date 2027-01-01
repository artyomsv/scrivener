package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.deletion.LoginServer.Answer;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * What each answer of Keycloak means for the login (docs/spec/09, section 11.1). The real Keycloak
 * is in KeycloakDeletedLoginTest.
 */
@Covers({"FR-16", "NFR-55"})
class LoginDeletionTest {

    private static final String USER = "00000000-0000-4000-8000-000000000001";
    private static final String ADMIN = "https://localhost:1/TEST/admin/realms/TEST-realm";
    private static final String REALM = "https://localhost:1/TEST/realms/TEST-realm";
    private static final String ASK_TOKEN = "POST " + REALM + "/protocol/openid-connect/token";
    private static final String DELETE = "DELETE " + ADMIN + "/users/" + USER;
    private static final String ASK_RIGHT =
            "DELETE " + ADMIN + "/attack-detection/brute-force/users/" + USER;

    private static final String TOKEN = "200 {\"access_token\": \"TEST-token\"}";

    private final List<String> asked = new ArrayList<>();
    private final List<String> tokens = new ArrayList<>();

    @Test
    void theLoginGoesWithOneToken() {
        assertEquals("gone", delete(TOKEN, "204"));

        assertEquals(List.of(ASK_TOKEN, DELETE), asked);
        assertEquals(List.of("", "Bearer TEST-token"), tokens);
    }

    /** Keycloak gives 403. A role that may also list the users would give 404. */
    @ParameterizedTest
    @ValueSource(strings = {"403", "404"})
    void aLoginThatIsNotThereIsGoneWhenTheRightIsThere(String status) {
        assertEquals("gone", delete(TOKEN, status, "204", status));

        assertEquals(List.of(ASK_TOKEN, DELETE, ASK_RIGHT, DELETE), asked);
    }

    /**
     * An operator gives the missing right back between the first two questions. So the first answer
     * was about the right, and the login is still there. The good answer to the test request alone
     * says nothing about the login: Keycloak gives it for a user who is there, too.
     */
    @ParameterizedTest
    @CsvSource({
        "204, gone",
        "403, gone",
        "404, gone",
        "503, unreachable",
        "401, token_refused",
        "200, other"
    })
    void aRightThatComesBackDeletesTheLogin(String again, String result) {
        assertEquals(result, delete(TOKEN, "403", "204", again));

        assertEquals(List.of(ASK_TOKEN, DELETE, ASK_RIGHT, DELETE), asked);
    }

    /** The memory of the process could go to a disk. The body is read again after the use. */
    @Test
    void theSecretAndTheFormAreOverwritten() {
        byte[] secret = "TEST-secret".getBytes(StandardCharsets.US_ASCII);
        byte[] form = AccountsLogin.form(secret);
        List<HttpRequest> sent = new ArrayList<>();
        LoginDeletion logins =
                new LoginDeletion(
                        REALM,
                        () -> secret,
                        request -> {
                            sent.add(request);
                            assertArrayEquals(form, RequestBody.of(request));
                            return new Answer(503, "");
                        });

        assertThrows(LoginDeletionException.class, () -> logins.delete(task(USER)));

        assertAll(
                () -> assertArrayEquals(new byte[secret.length], secret, "the secret"),
                () ->
                        assertArrayEquals(
                                new byte[form.length],
                                RequestBody.of(sent.getFirst()),
                                "the form"));
    }

    /**
     * A proxy refuses each DELETE, and lets each other method through. The login is still there.
     * With a test request that is no DELETE, this was "gone".
     */
    @Test
    void whenOnlyTheMethodDeleteIsBlockedTheTaskWaits() {
        List<String> sent = new ArrayList<>();
        LoginDeletion logins =
                new LoginDeletion(
                        REALM,
                        () -> "TEST-secret".getBytes(StandardCharsets.US_ASCII),
                        request -> {
                            sent.add(request.method());
                            if (request.method().equals("DELETE")) {
                                return new Answer(403, "");
                            }
                            return sent.size() == 1
                                    ? new Answer(200, "{\"access_token\": \"TEST-token\"}")
                                    : new Answer(400, "");
                        });

        assertEquals("right_missing", result(logins, USER));
        assertEquals(List.of("POST", "DELETE", "DELETE"), sent);
    }

    /** Each of them could also come while the login is still there. */
    @ParameterizedTest
    @CsvSource({
        "403, 403, right_missing",
        "404, 404, other",
        "403, 200, other",
        "403, 201, other",
        "403, 400, other",
        "403, 503, unreachable",
        "404, 403, right_missing",
        "403, 401, token_refused"
    })
    void withoutTheProofOfTheRightTheTaskWaits(String deleted, String right, String fault) {
        assertEquals(fault, delete(TOKEN, deleted, right));
    }

    @ParameterizedTest
    @CsvSource({
        "200, other",
        "202, other",
        "302, other",
        "400, other",
        "401, token_refused",
        "429, other",
        "500, unreachable",
        "503, unreachable"
    })
    void eachOtherAnswerIsNoDeletion(String status, String fault) {
        assertEquals(fault, delete(TOKEN, status));

        assertEquals(List.of(ASK_TOKEN, DELETE), asked);
    }

    /** Also for another realm at this address, which does not know our secret. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "400 {}|client_refused",
                "401 {}|client_refused",
                "404 {}|other",
                "302 {}|other",
                "502 {}|unreachable",
                "200 {}|other",
                "200 TEST|other",
                "200 {\"access_token\": 1}|other",
                "200 {\"access_token\": \"TEST token\"}|other"
            })
    void withoutATokenNothingIsDeleted(String answer, String fault) {
        assertEquals(fault, delete(answer));

        assertEquals(List.of(ASK_TOKEN), asked);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "TEST-user", "../clients", USER + "/logout", USER + "\n"})
    void anIdOfAnotherFormIsNotSent(String sub) {
        assertEquals("user_id_refused", deleteUser(sub));

        assertEquals(List.of(), asked);
    }

    /** Before that step the person could still have files that nobody else could delete. */
    @ParameterizedTest
    @EnumSource(value = DeletionStep.class, names = "ROWS", mode = EnumSource.Mode.EXCLUDE)
    void onlyTheStepAfterTheRowsDeletesALogin(DeletionStep step) {
        assertRefused(TestLoginDeletion.task(USER, DeletionTarget.ACCOUNT, step));
    }

    @ParameterizedTest
    @EnumSource(value = DeletionTarget.class, names = "ACCOUNT", mode = EnumSource.Mode.EXCLUDE)
    void onlyTheDeletionOfAnAccountDeletesALogin(DeletionTarget target) {
        assertRefused(TestLoginDeletion.task(USER, target, DeletionStep.ROWS));
    }

    @Test
    void noLetterOfTheSecretHasAMeaningInTheForm() {
        byte[] form = AccountsLogin.form("TEST&a=+%".getBytes(StandardCharsets.US_ASCII));

        assertEquals(
                "grant_type=client_credentials&client_id=docvault-accounts"
                        + "&client_secret=%54%45%53%54%26%61%3D%2B%25",
                new String(form, StandardCharsets.US_ASCII));
    }

    @Test
    void theTokenIsNotInTheTextOfTheAnswer() {
        assertFalse(new Answer(200, "CANARY-token").toString().contains("CANARY"));
    }

    private static DeletionTask task(String sub) {
        return TestLoginDeletion.task(sub, DeletionTarget.ACCOUNT, DeletionStep.ROWS);
    }

    private void assertRefused(DeletionTask task) {
        LoginDeletion logins = with(TOKEN, "204");

        assertThrows(IllegalStateException.class, () -> logins.delete(task));
        assertEquals(List.of(), asked);
    }

    private String delete(String... answers) {
        return deleteUser(USER, answers);
    }

    private String deleteUser(String sub, String... answers) {
        return result(with(answers), sub);
    }

    private static String result(LoginDeletion logins, String sub) {
        try {
            logins.delete(task(sub));
            return "gone";
        } catch (LoginDeletionException e) {
            return e.fault().toString();
        }
    }

    /** Each answer is a status, a space and the body. One question too many is an error. */
    private LoginDeletion with(String... answers) {
        Deque<String> next = new ArrayDeque<>(Arrays.asList(answers));
        return new LoginDeletion(
                REALM,
                () -> "TEST-secret".getBytes(StandardCharsets.US_ASCII),
                request -> {
                    remember(request);
                    String[] parts = next.remove().split(" ", 2);
                    return new Answer(
                            Integer.parseInt(parts[0]), parts.length == 2 ? parts[1] : "");
                });
    }

    private void remember(HttpRequest request) {
        asked.add(request.method() + " " + request.uri());
        tokens.add(request.headers().firstValue("Authorization").orElse(""));
    }
}
