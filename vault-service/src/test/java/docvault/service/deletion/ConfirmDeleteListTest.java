package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.service.document.TestUploads.Rows;
import docvault.service.log.LogLines;
import docvault.service.storage.StoreFault;
import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-OPS-21: what the command shows, and when it takes the yes of a person (docs/spec/02, section
 * 14.3). AfterRestoreAtStartTest starts it as a real command.
 */
@Covers("NFR-54")
class ConfirmDeleteListTest {

    private static final String NO_HASH = "0".repeat(64);

    private RestoredService restored;
    private String user;
    private int exitCode;

    @BeforeEach
    void restore() throws Exception {
        restored = new RestoredService("test_restore_command");
        user = restored.test.users.addWithIdOfKeycloak();
    }

    @AfterEach
    void drop() throws Exception {
        restored.close();
    }

    @Test
    void withoutTheWordItOnlyShowsNumbersAndRandomIds() throws Exception {
        Rows upload = restored.test.upload(user, 1);
        UUID there = restored.addEntry(user, upload);
        restored.plan.addRecord(DeletionTarget.UPLOAD, restored.vaultOf(user), UUID.randomUUID());
        restored.plan.addRecord(DeletionTarget.UPLOAD, UUID.randomUUID(), UUID.randomUUID());
        UUID account = restored.plan.addAccount(user, UUID.randomUUID());
        String unknown = UUID.randomUUID().toString();
        restored.plan.addAccount(unknown, null);
        restored.runTheScript();

        List<JsonObject> lines = run();

        assertEquals(0, exitCode);
        assertEquals(
                Set.of("ACCOUNT " + account, "UPLOAD " + there),
                lines.stream()
                        .filter(line -> line.getString("event").equals("delete_list_target"))
                        .map(line -> line.getString("targetType") + " " + line.getString("entryId"))
                        .collect(Collectors.toSet()));
        assertEquals(
                List.of("ACCOUNT 2 1 1", "UPLOAD 3 1 2", "null 5 null null"),
                lines.stream()
                        .filter(line -> line.getString("event").equals("delete_list_seen"))
                        .map(ConfirmDeleteListTest::numbers)
                        .toList());
        assertEquals(64, lines.getLast().getString("listHash").length());
        String text = lines.toString();
        for (String name :
                List.of(
                        user,
                        unknown,
                        restored.vaultOf(user).toString(),
                        upload.upload().value().toString())) {
            assertFalse(text.contains(name), "the log names a user, a vault or a record");
        }
        assertEquals("marked -", restored.mark());
        assertEquals(List.of(), restored.test.states(user));
    }

    @Test
    void withTheHashThePersonSaysYes() throws Exception {
        restored.addEntry(user, restored.test.upload(user, 1));
        restored.runTheScript();
        String hash = run().getLast().getString("listHash");

        List<JsonObject> lines = run("--real", hash);

        assertEquals(0, exitCode);
        assertEquals("delete_list_confirmed", lines.getLast().getString("event"));
        assertEquals(hash, lines.getLast().getString("listHash"));
        assertEquals("marked confirmed", restored.mark());
        assertEquals("1 1 4 1 0", restored.test.counts(user), "it deletes nothing itself");
    }

    @Test
    void anEntryBetweenTheTwoRunsIsRefused() throws Exception {
        restored.runTheScript();
        String hash = run().getLast().getString("listHash");
        restored.addEntry(user, restored.test.upload(user, 1));

        assertRefused("list_changed", "--real", hash);

        assertEquals("marked -", restored.mark());
    }

    /** Else the yes would wait for the next restore. */
    @Test
    void inANormalDatabaseThereIsNothingToConfirm() throws Exception {
        String hash = run().getLast().getString("listHash");

        assertRefused("not_restored", "--real", hash);

        assertEquals("- -", restored.mark());
    }

    @Test
    void aFaultHasItsCodeAndTheNameOfTheFile() {
        UUID broken = restored.plan.add("TEST");
        assertEquals(broken.toString(), assertRefused("entry_not_valid").getString("entryId"));
        assertRefused("entry_not_valid", "--real", NO_HASH);

        restored.test.list.fault = Optional.of(StoreFault.UNREACHABLE);
        assertRefused("unreachable");
    }

    @Test
    void aFaultOfTheDatabaseHasItsCode() throws Exception {
        restored.addEntry(user, restored.test.upload(user, 1));
        restored.database.ask("REVOKE SELECT ON vault.vault FROM docvault_worker");
        restored.database.ask("REVOKE SELECT (id, owner_sub) ON vault.vault FROM docvault_worker");

        assertRefused("database_refused");
    }

    @ParameterizedTest
    @ValueSource(strings = {"TEST-word", "--real", "--real TEST", "--real --real", "--real 0 0"})
    void aWordThatNobodyKnowsIsRefused(String words) {
        assertRefused("command_not_valid", words.split(" "));
    }

    @Test
    void withoutTheLoginOfTheDatabaseItEnds() {
        List<JsonObject> lines =
                LogLines.of(() -> exitCode = ConfirmDeleteList.run(Map.of(), List.of()));

        assertEquals(1, exitCode);
        assertEquals("database_config_not_valid", lines.getLast().getString("failureCode"));
    }

    private JsonObject assertRefused(String code, String... words) {
        List<JsonObject> lines = run(words);

        assertEquals(1, exitCode);
        assertEquals("delete_list_refused", lines.getLast().getString("event"));
        assertEquals(code, lines.getLast().getString("failureCode"));
        return lines.getLast();
    }

    private List<JsonObject> run(String... words) {
        return LogLines.of(() -> exitCode = restored.plan.command(words));
    }

    private static String numbers(JsonObject line) {
        return line.getString("targetType")
                + " "
                + line.getInteger("count")
                + " "
                + line.getInteger("withTarget")
                + " "
                + line.getInteger("withoutTarget");
    }
}
