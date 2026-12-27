package docvault.service.deletion.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.deletion.DeletionStep;
import docvault.service.deletion.DeletionTarget;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.TestVaults;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The ways of a task from one state to the next, and which task the worker finds. */
@Covers({"NFR-12", "NFR-55"})
class DeletionTaskDaoTest {

    private static final DeletionTaskDao DAO = new DeletionTaskDao();
    private static final DeletionPickDao PICK = new DeletionPickDao();
    private static final UUID FIRST = new UUID(0, 0);
    private static final Duration NOW = Duration.ZERO;

    private static final String STATES =
            """
            SELECT concat_ws(' ', step, state) FROM vault.deletion_task
             ORDER BY created_at
            """;

    private final TestVaults users = new TestVaults();
    private final UUID target = UUID.randomUUID();

    @AfterEach
    void close() {
        users.close();
    }

    @Test
    void aTaskGoesOnlyForward() {
        String user = users.add();
        plan(user, DeletionTarget.UPLOAD, NOW);
        UUID task = onlyTask(user).id();
        assertEquals(List.of("NEW PLANNED"), states(user));

        assertTrue(listTimeIsMissing(user, task));
        list(user, task);
        change(user, task);
        assertEquals(List.of("NEW PLANNED"), states(user));

        assertTrue(startRows(user, task));
        assertFalse(startRows(user, task));
        assertFalse(cancel(user));
        assertEquals(List.of("ROWS RUNNING"), states(user));

        assertFalse(listTimeIsMissing(user, task));
        list(user, task);
        list(user, task);
        assertEquals(List.of("LISTED RUNNING"), states(user));
        assertTrue(listTimeIsMissing(user, task));

        change(user, task);
        assertTrue(isDone(user));
        assertEquals(List.of(), found(user));
        assertFalse(startRows(user, task));
    }

    /** The list takes no entry for a while, and the files go in the meantime. */
    @Test
    void aTaskWithoutItsEntryIsNotDone() {
        String user = users.add();
        plan(user, DeletionTarget.UPLOAD, NOW);
        UUID task = onlyTask(user).id();
        assertTrue(startRows(user, task));

        change(user, task);
        change(user, task);
        assertEquals(List.of("OBJECTS RUNNING"), states(user));
        assertFalse(listTimeIsMissing(user, task));

        list(user, task);
        assertTrue(isDone(user));
    }

    @Test
    void aCancelledTaskNeverStarts() {
        String user = users.add();
        plan(user, DeletionTarget.UPLOAD, NOW);
        UUID task = onlyTask(user).id();

        assertTrue(cancel(user));
        assertFalse(cancel(user));

        assertFalse(startRows(user, task));
        assertEquals(List.of(), found(user));
    }

    /** The one who found it can be slow. So the time counts again in the change itself. */
    @Test
    void aTaskWaitsForItsTime() {
        String user = users.add();
        plan(user, DeletionTarget.UPLOAD, Duration.ofHours(1));
        UUID task =
                users.asUser(
                        user,
                        tx ->
                                tx.one(
                                                "SELECT id FROM vault.deletion_task",
                                                Binder.NONE,
                                                row -> row.getObject(1, UUID.class))
                                        .orElseThrow());

        assertEquals(List.of(), found(user));
        assertFalse(startRows(user, task));
    }

    @Test
    void theWorkerFindsOnlyTargetsWithSteps() {
        String user = users.add();
        for (DeletionTarget kind : DeletionTarget.values()) {
            if (kind != DeletionTarget.ACCOUNT) {
                plan(user, kind, NOW);
            }
        }
        VaultId vault = users.load(user).id();

        List<TaskRow> found = found(user);

        assertEquals(
                List.of(DeletionTarget.UPLOAD, DeletionTarget.DOCUMENT),
                found.stream().map(TaskRow::target).sorted().toList());
        for (TaskRow row : found) {
            assertEquals(
                    new TaskRow(
                            row.id(),
                            user,
                            Optional.of(vault),
                            row.target(),
                            target,
                            DeletionStep.NEW),
                    row);
            assertFalse(row.toString().contains(user), row::toString);
        }
    }

    @Test
    void eachPartStartsAfterTheLastOne() {
        String user = users.add();
        for (int number = 0; number < 3; number++) {
            plan(user, DeletionTarget.DOCUMENT, NOW);
        }
        List<UUID> all = found(user).stream().map(TaskRow::id).toList();

        List<UUID> rest =
                users.asWorker(tx -> PICK.due(tx, all.getFirst(), 1)).stream()
                        .map(TaskRow::id)
                        .toList();

        assertEquals(3, all.size());
        assertEquals(List.of(all.get(1)), rest);
    }

    @Test
    void aTaskOfAnotherUserStays() {
        String a = users.add();
        String b = users.add();
        plan(a, DeletionTarget.UPLOAD, NOW);
        UUID task = onlyTask(a).id();

        assertFalse(cancel(b));
        assertFalse(
                users.holds(
                        b,
                        users.load(a),
                        (tx, vault) -> DAO.cancel(tx, vault, DeletionTarget.UPLOAD, target)));
        assertFalse(startRows(b, task));
        change(b, task);

        assertEquals(List.of("NEW PLANNED"), states(a));
    }

    private void plan(String user, DeletionTarget kind, Duration wait) {
        users.with(
                user,
                (tx, vault) -> {
                    DAO.plan(tx, vault, kind, target, wait);
                    return "";
                });
    }

    private boolean cancel(String user) {
        return users.holds(
                user, (tx, vault) -> DAO.cancel(tx, vault, DeletionTarget.UPLOAD, target));
    }

    private boolean startRows(String user, UUID task) {
        return users.asUser(user, tx -> DAO.startRows(tx, task));
    }

    private boolean isDone(String user) {
        return states(user).equals(List.of("LISTED DONE"));
    }

    private void list(String user, UUID task) {
        users.asUser(
                user,
                tx -> {
                    DAO.setListed(tx, task);
                    return "";
                });
    }

    private void change(String user, UUID task) {
        users.asUser(
                user,
                tx -> {
                    DAO.setObjectsGone(tx, task);
                    return "";
                });
    }

    private boolean listTimeIsMissing(String user, UUID task) {
        return users.asUser(user, tx -> DAO.timeToList(tx, task).isEmpty());
    }

    private TaskRow onlyTask(String user) {
        List<TaskRow> found = found(user);
        assertEquals(1, found.size());
        return found.getFirst();
    }

    private List<TaskRow> found(String user) {
        return users.asWorker(tx -> PICK.due(tx, FIRST, 100)).stream()
                .filter(row -> row.sub().equals(user))
                .toList();
    }

    private List<String> states(String user) {
        return users.asUser(user, tx -> tx.list(STATES, Binder.NONE, row -> row.getString(1)));
    }
}
