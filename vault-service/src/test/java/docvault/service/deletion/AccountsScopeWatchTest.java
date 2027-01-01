package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.deletion.LoginServer.Answer;
import docvault.service.log.LogLines;
import io.quarkus.runtime.LaunchMode;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * What the log says about the scope for the admin API (docs/spec/09, section 11.1). The real
 * Keycloak is in KeycloakDeletedLoginTest.
 */
@Covers({"FR-16", "NFR-55"})
class AccountsScopeWatchTest {

    private static final String WITH_SCOPE = "basic kc-admin-api roles";
    private static final String WITHOUT_SCOPE = "basic roles";

    /** One permit for each question to Keycloak. */
    private final Semaphore asked = new Semaphore(0);

    private boolean isOn = true;
    private AccountsScopeWatch watch;

    @AfterEach
    void stop() {
        if (watch != null) {
            watch.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"kc-admin-api", WITH_SCOPE, "basic kc-admin-api"})
    void aScopeThatIsThereWritesNoLine(String scope) {
        assertEquals(List.of(), linesFor(200, answer(scope)));
        assertEquals(1, asked.availablePermits());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", WITHOUT_SCOPE, "basic KC-ADMIN-API"})
    void aMissingScopeHasItsOwnWarning(String scope) {
        assertEquals(List.of("WARN accounts_scope_missing null"), linesFor(200, answer(scope)));
    }

    @Test
    void anAnswerWithoutTheFieldNamesNoScope() {
        assertEquals(
                List.of("WARN accounts_scope_missing null"),
                linesFor(200, "{\"access_token\": \"TEST-token\"}"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"kc-admin-api-old", "my-kc-admin-api", "basic kc-admin-api.read roles"})
    void aPartOfAWordIsNotTheScope(String scope) {
        assertEquals(List.of("WARN accounts_scope_missing null"), linesFor(200, answer(scope)));
    }

    /** Nobody knows the scope then, so the line must not say that it is missing. */
    @ParameterizedTest
    @CsvSource({"503, unreachable", "404, other", "401, client_refused", "200, other"})
    void withoutATokenTheLineSaysNothingAboutTheScope(int status, String fault) {
        assertEquals(List.of("WARN accounts_scope_not_checked " + fault), linesFor(status, "TEST"));
    }

    @Test
    void aFaultOfOurOwnDoesNotEndTheThread() {
        watch =
                new AccountsScopeWatch(
                        () -> {
                            throw new IllegalStateException("CANARY-message");
                        },
                        () -> true,
                        Duration.ofDays(1));

        assertEquals(List.of("WARN accounts_scope_not_checked other"), lines(watch::round));
    }

    @Test
    void whileTheFlagIsOffNobodyAsks() {
        isOn = false;

        assertEquals(List.of(), linesFor(200, answer(WITHOUT_SCOPE)));
        assertEquals(0, asked.availablePermits());
    }

    /** The search looks at the whole output, because a token is in no field of a line. */
    @Test
    void theTokenAndTheSecretAreNotInTheLog() {
        watch = with(200, answer(WITHOUT_SCOPE));
        PrintStream output = System.out;
        ByteArrayOutputStream held = new ByteArrayOutputStream();
        System.setOut(new PrintStream(held, true, StandardCharsets.UTF_8));
        try {
            watch.round();
        } finally {
            System.setOut(output);
        }

        String text = held.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("accounts_scope_missing"), "the line of the warning is there");
        assertFalse(text.contains("CANARY"), "no token and no secret");
        assertFalse(new AccountsToken("CANARY-token", "").toString().contains("CANARY"));
    }

    @Test
    void withAMissingScopeTheServiceStarts() {
        AccountsToken without = new AccountsToken("TEST-token", WITHOUT_SCOPE);
        AtomicBoolean isFirst = new AtomicBoolean(true);
        watch =
                new AccountsScopeWatch(
                        () -> isFirst.getAndSet(false) ? without : waitForTheEnd(),
                        () -> true,
                        Duration.ofMillis(1));

        List<String> lines =
                lines(() -> {
                    assertDoesNotThrow(() -> watch.start(LaunchMode.NORMAL));
                    // The second question comes after the line of the first one.
                    waitForTheQuestion();
                });

        assertEquals("WARN accounts_scope_missing null", lines.getFirst());
    }

    /** Keycloak takes the question and does not answer. */
    @Test
    void theStartDoesNotWaitForKeycloak() {
        watch = new AccountsScopeWatch(this::waitForTheEnd, () -> true, Duration.ofDays(1));

        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> watch.start(LaunchMode.NORMAL));

        waitForTheQuestion();
    }

    @Test
    void itAsksOnceADay() {
        assertEquals(Duration.ofDays(1), AccountsScopeWatch.PAUSE);
    }

    /** No answer comes before the service ends. */
    private AccountsToken waitForTheEnd() {
        asked.release();
        try {
            new CountDownLatch(1).await();
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
        }
        return new AccountsToken("TEST-token", WITH_SCOPE);
    }

    private void waitForTheQuestion() {
        try {
            assertTrue(asked.tryAcquire(20, TimeUnit.SECONDS), "Keycloak is asked");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static String answer(String scope) {
        return "{\"access_token\": \"CANARY-token\", \"scope\": \"" + scope + "\"}";
    }

    private List<String> linesFor(int status, String body) {
        watch = with(status, body);
        return lines(watch::round);
    }

    private AccountsScopeWatch with(int status, String body) {
        AccountsLogin accounts =
                new AccountsLogin(
                        "https://localhost:1/realms/TEST-realm",
                        () -> "CANARY-secret".getBytes(StandardCharsets.US_ASCII),
                        _ -> {
                            asked.release();
                            return new Answer(status, body);
                        });
        return new AccountsScopeWatch(accounts::token, () -> isOn, Duration.ofDays(1));
    }

    /** Level, event and code of each line. */
    private static List<String> lines(Runnable work) {
        return LogLines.of(work).stream()
                .map(line ->
                        line.getString("level")
                                + " "
                                + line.getString("event")
                                + " "
                                + line.getString("failureCode"))
                .toList();
    }
}
