package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.AllRows;
import docvault.service.db.UserRows;
import docvault.service.log.LogLines;
import docvault.service.storage.ObjectStoreException;
import docvault.service.storage.StoreFault;
import io.vertx.core.json.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The steps LOGIN and LISTED of a deleted account (docs/spec/02, section 14.2). */
@Covers({"FR-16", "NFR-55"})
class AccountEndTest {

    private static final Path REALM = Path.of("../deploy/keycloak/realm-docvault.json");

    private static final Pattern TOKEN_LIFE =
            Pattern.compile(
                    "\"(?:accessTokenLifespan|access\\.token\\.lifespan)\": \"?([0-9]+)\"?");

    private final TestAccounts accounts = new TestAccounts();
    private final TestAccountEnd end = new TestAccountEnd(accounts);
    private final String user = accounts.users.add();

    @AfterEach
    void close() {
        accounts.close();
    }

    @Test
    void afterTheLastStepNothingLinksTheLogToThePerson() throws Exception {
        UserRows rows = UserRows.add(accounts.connections, user);
        try {
            String logId = end.logIdOf(user);
            TestPurge.passMinutes(rows.upload(), 120);
            accounts.start(user, "KEYS", "RUNNING");

            end.run(user);

            assertEquals(Set.of("vault.deletion_task"), UserRows.tablesWith(user));
            end.letTheTokensEnd();
            end.run(user);
            end.letTheTokensEnd();
            end.run(user);

            assertEquals(Set.of(), UserRows.tablesWith(user));
            assertEquals(Set.of("audit.access_log"), UserRows.tablesWith(logId));
            assertEquals("ACCOUNT_DELETED", AllRows.actionsOf(logId).getLast());
            assertEquals(List.of(user), end.asked);
            assertEquals(List.of(user, user, user), accounts.lostFeeds);
        } finally {
            rows.remove();
        }
    }

    /** All other steps are done when Keycloak hears of it. */
    @Test
    void theLoginGoesAfterTheEntryAndBeforeTheUser() throws Exception {
        String logId = end.logIdOf(user);
        accounts.start(user, "KEYS", "RUNNING");
        end.atKeycloak =
                task -> {
                    assertEquals(List.of("ROWS RUNNING"), accounts.deletions.states(user));
                    assertTrue(accounts.deletions.list.entries.containsKey(task.id()));
                    assertTrue(end.hasUser(user), "the user is there until Keycloak confirmed");
                };

        end.run(user);

        assertEquals(List.of(user), end.asked);
        assertEquals(List.of("LOGIN RUNNING"), accounts.deletions.states(user));
        assertFalse(end.hasUser(user));
        assertEquals(List.of("ACCOUNT_DELETED"), AllRows.actionsOf(logId));
    }

    /** The entry of an earlier run does not count. */
    @Test
    void withoutTheEntryOfThisRunTheLoginStays() {
        end.atRows(user);
        accounts.deletions.list.fault = Optional.of(StoreFault.UNREACHABLE);

        assertThrows(ObjectStoreException.class, () -> end.run(user));

        assertEquals(List.of(), end.asked);
        assertWaitsAtRows();
        accounts.deletions.list.fault = Optional.empty();
        end.run(user);
        assertEquals(List.of("LOGIN RUNNING"), accounts.deletions.states(user));
    }

    /** Only the code is in the log. The task waits, and the next round tries again. */
    @ParameterizedTest
    @EnumSource
    void aFaultOfKeycloakKeepsTheUserAndTheTask(LoginDeletionFault fault) throws Exception {
        String logId = end.logIdOf(user);
        UUID task = end.atRows(user).id();
        end.atKeycloak =
                _ -> {
                    throw new LoginDeletionException(fault);
                };

        List<JsonObject> lines =
                LogLines.of(() -> assertThrows(LoginDeletionException.class, () -> end.run(user)));

        assertEquals(1, lines.size(), lines::toString);
        assertHasCode(lines.getFirst(), "account_login_not_deleted", fault.toString());
        assertNamesNobody(lines, logId);
        assertWaitsAtRows();
        assertEquals(List.of(), AllRows.actionsOf(logId));
        assertTrue(accounts.deletions.list.entries.containsKey(task));
        end.atKeycloak = _ -> {};
        end.run(user);
        assertEquals(List.of("LOGIN RUNNING"), accounts.deletions.states(user));
    }

    /** For example a fault in our own code. Its text could name the user. */
    @Test
    void anUnknownFaultHasACodeToo() {
        String logId = end.logIdOf(user);
        end.atRows(user);
        end.atKeycloak =
                task -> {
                    throw new IllegalStateException(task.sub());
                };

        List<JsonObject> lines =
                LogLines.of(() -> assertThrows(IllegalStateException.class, () -> end.run(user)));

        assertHasCode(lines.getFirst(), "account_login_not_deleted", "other");
        assertNamesNobody(lines, logId);
        assertWaitsAtRows();
    }

    @Test
    void theFaultOfOneAccountDoesNotStopTheOthers() {
        String other = accounts.users.add();
        String logId = end.logIdOf(user);
        List<DeletionTask> tasks = List.of(end.atRows(user), end.atRows(other));
        end.atKeycloak =
                task -> {
                    if (task.sub().equals(user)) {
                        throw new LoginDeletionException(LoginDeletionFault.RIGHT_MISSING);
                    }
                };

        List<JsonObject> lines =
                LogLines.of(() -> new DeletionRun(_ -> tasks, end.steps(), () -> true).round());

        assertWaitsAtRows();
        assertEquals(List.of("LOGIN RUNNING"), accounts.deletions.states(other));
        assertEquals(2, lines.size(), lines::toString);
        assertHasCode(lines.getLast(), "deletion_run_failed", "right_missing");
        assertNamesNobody(lines, logId);
    }

    /** An old token of the person can be good until then, and only the task knows the person. */
    @Test
    void theTaskStaysUntilNoOldTokenIsGood() {
        end.atRows(user);
        end.run(user);
        end.run(user);

        end.clock.skip(AccountEnd.OLD_TOKENS.minusSeconds(60));
        end.run(user);
        assertEquals(List.of("LOGIN RUNNING"), accounts.deletions.states(user));

        // A new process does not know how long the old one has waited.
        end.restart();
        end.clock.skip(Duration.ofSeconds(60));
        end.run(user);
        assertEquals(List.of("LOGIN RUNNING"), accounts.deletions.states(user));

        end.letTheTokensEnd();
        end.run(user);
        assertEquals(List.of(), accounts.deletions.states(user));
    }

    /** A longer life in the realm needs a longer wait. */
    @Test
    void theWaitIsTwoTimesTheLifeOfAToken() throws Exception {
        Matcher life = TOKEN_LIFE.matcher(Files.readString(REALM));
        assertTrue(life.find(), "the realm has a life of the token");
        do {
            long seconds = Long.parseLong(life.group(1));
            assertTrue(AccountEnd.OLD_TOKENS.toSeconds() >= 2 * seconds, "life: " + seconds);
        } while (life.find());
    }

    /** S3 took the entry, and it is not there. */
    @Test
    void aLostEntryKeepsTheTask() {
        UUID task = atTheLastStep();
        accounts.deletions.list.after = () -> accounts.deletions.list.entries.remove(task);

        assertTheTaskStays();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "TEST-no-json",
                "{}",
                "{\"vaultId\":\"00000000-0000-4000-8000-000000000000\","
                        + "\"targetType\":\"ACCOUNT\",\"at\":\"1970-01-01T00:00:00Z\"}",
            })
    void anotherContentOfTheEntryKeepsTheTask(String content) {
        UUID task = atTheLastStep();
        accounts.deletions.list.after = () -> accounts.deletions.list.entries.put(task, content);

        assertTheTaskStays();
    }

    /** An entry without one of them could miss the account after a restore. */
    @ParameterizedTest
    @ValueSource(strings = {"sub", "vaultId", "targetType", "at"})
    void anEntryWithoutAFieldKeepsTheTask(String field) {
        UUID task = atTheLastStep();
        Map<UUID, String> entries = accounts.deletions.list.entries;
        accounts.deletions.list.after =
                () -> {
                    JsonObject entry = new JsonObject(entries.get(task));
                    assertNotNull(entry.remove(field), field);
                    entries.put(task, entry.encode());
                };

        assertTheTaskStays();
    }

    private UUID atTheLastStep() {
        UUID task = end.atRows(user).id();
        end.run(user);
        end.run(user);
        end.letTheTokensEnd();
        return task;
    }

    private void assertTheTaskStays() {
        assertThrows(MissingEntryException.class, () -> end.run(user));
        assertEquals(List.of("LOGIN RUNNING"), accounts.deletions.states(user));

        accounts.deletions.list.after = () -> {};
        end.run(user);
        assertEquals(List.of(), accounts.deletions.states(user));
    }

    private void assertWaitsAtRows() {
        assertEquals(List.of("ROWS RUNNING"), accounts.deletions.states(user));
        assertTrue(end.hasUser(user));
    }

    private static void assertHasCode(JsonObject line, String event, String code) {
        assertTrue(line.encode().contains("\"" + event + "\""), line::encode);
        assertEquals(code, line.getString("failureCode"), line::encode);
    }

    private void assertNamesNobody(List<JsonObject> lines, String logId) {
        assertFalse(lines.toString().contains(user), lines::toString);
        assertFalse(lines.toString().contains(logId), lines::toString);
    }
}
