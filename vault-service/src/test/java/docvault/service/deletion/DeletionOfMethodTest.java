package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.log.LogLines;
import docvault.service.storage.StoreFault;
import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The entry of a removed unlock method in the delete list (docs/spec/01, sections 6.2 and 16.1).
 */
@Covers("NFR-54")
class DeletionOfMethodTest {

    private static final String LISTED = "LISTED DONE";

    private final TestDeletions test = new TestDeletions();
    private final String user = test.users.add();
    private final UUID method = UUID.randomUUID();

    @AfterEach
    void close() {
        test.close();
    }

    @Test
    void aRemovedMethodGetsItsEntry() {
        remove();
        assertEquals(List.of("OBJECTS RUNNING"), test.states(user));

        test.run().round();

        assertEquals(List.of(LISTED), test.states(user));
        assertEquals(1, test.list.entries.size());
        JsonObject entry = new JsonObject(test.list.entries.values().iterator().next());
        assertEquals("UNLOCK_METHOD", entry.getString("targetType"));
        assertEquals(method.toString(), entry.getString("targetId"));
        assertEquals(test.users.load(user).id().value().toString(), entry.getString("vaultId"));
    }

    /** The files of the vault have nothing to do with it. */
    @Test
    void aFaultOfTheFilesDoesNotDelayTheEntry() {
        UUID upload = test.upload(user, 1).upload().value();
        test.plan(user, DeletionTarget.UPLOAD, upload);
        test.store.fault = Optional.of(StoreFault.OTHER);
        remove();

        LogLines.of(() -> test.run().round());

        assertEquals(
                Set.of(method.toString(), upload.toString()),
                test.list.entries.values().stream()
                        .map(entry -> new JsonObject(entry).getString("targetId"))
                        .collect(Collectors.toSet()));
        assertEquals(
                List.of("LISTED DONE", "LISTED RUNNING"),
                test.states(user).stream().sorted().toList());
    }

    /** After a restore, the method list still needs the row. Only a key change may delete it. */
    @Test
    void aPlannedTaskOfARestoreWaits() {
        test.plan(user, DeletionTarget.UNLOCK_METHOD, method);

        test.run().round();

        assertEquals(List.of("NEW PLANNED"), test.states(user));
        assertTrue(test.list.entries.isEmpty());
    }

    @Test
    void aKeyChangeEndsThePlannedTaskOfARestoreAndWritesANewEntry() {
        test.plan(user, DeletionTarget.UNLOCK_METHOD, method);
        test.plan(user, DeletionTarget.UNLOCK_METHOD, UUID.randomUUID());

        remove();

        // The entry of the first removal can be gone after 40 days. The other method still waits.
        assertEquals(List.of(LISTED, "NEW PLANNED", "OBJECTS RUNNING"), sortedStates());
        test.run().round();
        assertEquals(List.of(LISTED, LISTED, "NEW PLANNED"), sortedStates());
        assertEquals(
                List.of(method.toString()),
                test.list.entries.values().stream()
                        .map(entry -> new JsonObject(entry).getString("targetId"))
                        .toList());
    }

    private List<String> sortedStates() {
        return test.states(user).stream().sorted().toList();
    }

    private void remove() {
        test.users.with(
                user,
                (tx, vault) -> {
                    test.deletions.methodGoes(tx, vault, method);
                    return "";
                });
    }
}
