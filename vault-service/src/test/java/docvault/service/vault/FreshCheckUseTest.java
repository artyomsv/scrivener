package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static docvault.service.vault.VaultCall.fromOurPage;
import static docvault.service.vault.VaultCall.made;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T-VCO-09: an action goes on only with its own fresh check (docs/spec/01, section 14). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-04", "FR-09", "FR-18", "FR-71"})
class FreshCheckUseTest {

    /** They are used when their key comes, and the invitation comes later. */
    private static final Set<CheckPurpose> WITHOUT_ACTION =
            EnumSet.of(
                    CheckPurpose.UNLOCK,
                    CheckPurpose.ENROL_METHOD,
                    CheckPurpose.TEST_METHOD,
                    CheckPurpose.INVITE_MEMBER);

    private static UnlockUsers users;

    @Inject OpenVaults vaults;

    private User user;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new UnlockUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void openAVault() throws Exception {
        user = withAnOpenVault();
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    /** A new purpose is in this list by itself, and then it needs an action in the probe. */
    static Stream<Arguments> eachPurposeWithEachKind() {
        return EnumSet.complementOf(EnumSet.copyOf(WITHOUT_ACTION)).stream()
                .flatMap(purpose ->
                        Stream.of(MethodKind.values()).map(kind -> Arguments.of(purpose, kind)));
    }

    @ParameterizedTest
    @MethodSource("eachPurposeWithEachKind")
    void anActionNeedsItsOwnFreshCheck(CheckPurpose purpose, MethodKind kind) throws Exception {
        CheckPurpose another =
                purpose == CheckPurpose.EXPORT ? CheckPurpose.GIVE_CONSENT : CheckPurpose.EXPORT;
        String action = purpose.name();

        assertNoCheck(send(user, action, null));
        assertNoCheck(send(user, action, "TEST"));
        assertNoCheck(send(user, action, UUID.randomUUID().toString()));
        assertNoCheck(send(user, action, started(user, purpose, kind)));
        assertNoCheck(send(user, action, passed(user, another, kind)));

        String check = passed(user, purpose, kind);
        HttpResponse<String> done = send(user, action, check);
        assertEquals(200, done.statusCode(), done::body);
        assertNoCheck(send(user, action, check));

        String old = passed(user, purpose, kind);
        user.change(
                """
                UPDATE session.unlock_check SET expires_at = now() - interval '1 second'
                 WHERE state = 'PASSED' AND id = '%s'
                """
                        .formatted(old));
        assertNoCheck(send(user, action, old));
    }

    @Test
    void afterAFailedActionTheCheckIsStillGood() throws Exception {
        String check = passed(user, CheckPurpose.EXPORT, MethodKind.VAULT_CODE);

        assertRefused(409, "state_conflict", send(user, "fails", check));
        assertEquals(List.of("PASSED", "USED"), user.checks());

        assertEquals(200, send(user, "EXPORT", check).statusCode());
        assertEquals(List.of("USED", "USED"), user.checks());
    }

    @Test
    void theCheckOfAnotherUserIsTheSameAsNone() throws Exception {
        String foreign = passed(user, CheckPurpose.EXPORT, MethodKind.VAULT_CODE);
        User other = withAnOpenVault();

        HttpResponse<String> answer = send(other, "EXPORT", foreign);

        assertNoCheck(answer);
        assertEquals(
                fieldsOf(send(other, "EXPORT", UUID.randomUUID().toString())), fieldsOf(answer));
        assertEquals(List.of("PASSED", "USED"), user.checks());
    }

    /** Else a stolen check would work in the browser of another login. */
    @Test
    void theCheckOfAnotherLoginOfTheSameUserIsTheSameAsNone() throws Exception {
        String check = passed(user, CheckPurpose.EXPORT, MethodKind.VAULT_CODE);
        UnlockCall second = UnlockCall.logIn(user.sub, Instant.now());
        HttpResponse<String> opened = second.unlock(MethodKind.VAULT_CODE, TestKeys.CODE_KEY);
        assertEquals(200, second.keepCookie(opened).statusCode(), opened::body);

        assertNoCheck(send(second, "EXPORT", check, null));

        assertEquals(200, send(user, "EXPORT", check).statusCode());
    }

    @Test
    void ofTwoRequestsAtTheSameTimeOnlyOneUsesTheCheck() throws Exception {
        for (int round = 0; round < 5; round++) {
            String check = passed(user, CheckPurpose.EXPORT, MethodKind.VAULT_CODE);
            CyclicBarrier start = new CyclicBarrier(2);
            Callable<HttpResponse<String>> request =
                    () -> {
                        start.await(10, TimeUnit.SECONDS);
                        return send(user, "EXPORT", check);
                    };
            List<HttpResponse<String>> answers = new ArrayList<>();
            try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
                for (Future<HttpResponse<String>> one :
                        threads.invokeAll(List.of(request, request))) {
                    answers.add(one.get());
                }
            }
            answers.sort(Comparator.comparingInt(HttpResponse::statusCode));
            assertEquals(200, answers.getFirst().statusCode());
            assertNoCheck(answers.getLast());
        }
    }

    /** The first answer can be lost on its way. */
    @Test
    void aRepeatedRequestPassesWithItsUsedCheck() throws Exception {
        String check = passed(user, CheckPurpose.EXPORT, MethodKind.VAULT_CODE);
        String key = UUID.randomUUID().toString();

        HttpResponse<String> first = send(user, "once", check, key);
        assertEquals(200, first.statusCode(), first::body);
        HttpResponse<String> second = send(user, "once", check, key);

        assertEquals(200, second.statusCode(), second::body);
        assertEquals(first.body(), second.body());
        assertNoCheck(send(user, "once", check, UUID.randomUUID().toString()));
    }

    /** Else a new action without a check would work, and nobody would see it. */
    @ParameterizedTest
    @ValueSource(strings = {"forgotten", "other"})
    void aFaultOfTheActionIsNoSuccess(String action) throws Exception {
        for (CheckPurpose purpose : List.of(CheckPurpose.EXPORT, CheckPurpose.GIVE_CONSENT)) {
            String check = passed(user, purpose, MethodKind.VAULT_CODE);

            assertRefused(500, "internal_error", send(user, action, check));
        }
    }

    private static User withAnOpenVault() throws Exception {
        User user = users.add();
        assertEquals(200, user.browser.keepCookie(user.unlock()).statusCode());
        return user;
    }

    private static String started(User user, CheckPurpose purpose, MethodKind kind)
            throws Exception {
        return made(user.browser.start(purpose, kind, null)).getString("id");
    }

    private static String passed(User user, CheckPurpose purpose, MethodKind kind)
            throws Exception {
        String check = started(user, purpose, kind);
        String key = kind == MethodKind.VAULT_CODE ? TestKeys.CODE_KEY : TestKeys.RECOVERY_KEY;
        HttpResponse<String> answer = user.browser.send(check, key);
        assertEquals(200, answer.statusCode(), answer::body);
        return check;
    }

    private static HttpResponse<String> send(User user, String action, String check)
            throws Exception {
        return send(user, action, check, null);
    }

    private static HttpResponse<String> send(User user, String action, String check, String key)
            throws Exception {
        return send(user.browser, action, check, key);
    }

    private static HttpResponse<String> send(
            UnlockCall login, String action, String check, String key) throws Exception {
        List<String> headers = new ArrayList<>(fromOurPage());
        if (check != null) {
            headers.addAll(List.of(FreshChecks.HEADER, check));
        }
        if (key != null) {
            headers.addAll(List.of("Idempotency-Key", key));
        }
        return login.browser()
                .send("POST", FreshCheckProbe.START + action, "{}", headers.toArray(String[]::new));
    }

    private static void assertNoCheck(HttpResponse<String> answer) {
        assertRefused(403, "fresh_check_required", answer);
    }

    private static JsonObject fieldsOf(HttpResponse<String> answer) {
        JsonObject fields = new JsonObject(answer.body());
        fields.remove("requestId");
        return fields;
    }
}
