package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.deletion.dao.RestoreDao;
import docvault.service.deletion.dao.RestoredTargetDao;
import docvault.service.deletion.dao.TaskRow;
import docvault.service.document.TestUploads.Rows;
import docvault.service.log.LogLines;
import docvault.service.storage.DeleteListFile;
import docvault.service.storage.MemoryList;
import docvault.service.storage.StoreFault;
import io.vertx.core.json.JsonObject;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * T-OPS-24: false entries of the delete list in a normal service (docs/spec/02, section 14.3). Each
 * of them has an alarm, and nothing is ever deleted.
 */
@Covers({"NFR-54", "NFR-55"})
class DeleteListWatchTest {

    private static final LocalDate DAY = LocalDate.of(1970, 1, 1);

    private static final String ADD_ACCOUNT =
            """
            INSERT INTO vault.deletion_task (id, sub, target_type, step, state)
            VALUES (gen_random_uuid(), current_setting('docvault.sub'), 'ACCOUNT', ?, ?)
            """;

    private final TestDeletions test = new TestDeletions();
    private final MemoryList list = test.list;
    private final String user = test.users.addWithIdOfKeycloak();
    private final DeleteListWatch watch = watch(new RestoreDao(), () -> true);

    @AfterEach
    void close() {
        watch.close();
        test.close();
    }

    @Test
    void aFalseEntryOfEachKindHasOneAlarm() {
        Rows upload = test.upload(user, 1);
        UUID ofUpload = addRecord(DeletionTarget.UPLOAD, upload.upload().value());
        UUID ofMethod = addRecord(DeletionTarget.UNLOCK_METHOD, addMethod());
        UUID ofAccount = add(account(user));
        addRecord(DeletionTarget.UPLOAD, UUID.randomUUID());

        List<JsonObject> lines = look(Duration.ofDays(1));

        assertEquals(
                List.of(
                                alarm(DeletionTarget.UPLOAD, ofUpload),
                                alarm(DeletionTarget.UNLOCK_METHOD, ofMethod),
                                alarm(DeletionTarget.ACCOUNT, ofAccount))
                        .stream()
                        .sorted()
                        .toList(),
                lines.stream().limit(3).map(DeleteListWatchTest::text).sorted().toList());
        assertEquals("delete_list_checked 4 3", text(lines.getLast()));
        assertEquals(4, lines.size());
    }

    @Test
    void aFalseEntryDeletesNothing() {
        Rows upload = test.upload(user, 1);
        String before = test.counts(user);
        addRecord(DeletionTarget.UPLOAD, upload.upload().value());
        add(account(user));
        look(Duration.ofDays(1));

        LogLines.of(() -> test.run().round());
        assertEquals(before, test.counts(user));
        assertEquals(List.of(), test.states(user), "no task");
        assertTrue(test.store.files.containsKey(upload.name()));
        assertEquals(2, list.files.size(), "a person removes the entry");
    }

    @Test
    void theLinesNameNoUserVaultOrRecord() {
        Rows upload = test.upload(user, 1);
        addRecord(DeletionTarget.UPLOAD, upload.upload().value());
        add(account(user));

        String log = look(Duration.ofDays(1)).toString();

        assertTrue(log.contains("delete_list_checked"), log);
        assertFalse(log.contains(user), "the log names a user");
        assertFalse(log.contains(test.users.load(user).id().value().toString()), log);
        assertFalse(log.contains(upload.upload().value().toString()), log);
    }

    @Test
    void theAlarmComesOnceAndAgainForAnEntryThatCameBack() {
        UUID entry = add(account(user));
        String alarm = alarm(DeletionTarget.ACCOUNT, entry);
        assertEquals(List.of(alarm, "delete_list_checked 1 1"), texts());
        assertEquals(List.of("delete_list_checked 1 1"), texts());

        DeleteListFile file = new DeleteListFile(DAY, entry);
        list.files.remove(file);
        assertEquals(List.of("delete_list_checked 0 0"), texts());
        list.files.add(file);
        assertEquals(List.of(alarm, "delete_list_checked 1 1"), texts());
    }

    @Test
    void oneLookHasNotMoreThanItsMostAlarms() {
        for (int number = 0; number <= DeleteListWatch.MOST_ALARMS; number++) {
            add(account(user));
        }

        List<String> first = texts();
        List<String> second = texts();

        assertEquals(DeleteListWatch.MOST_ALARMS + 1, first.size());
        assertEquals("delete_list_checked 101 101", first.getLast());
        assertEquals(2, second.size(), "the one that was left");
    }

    /** Its entry comes after the keys, and the row of the user stays until the login is gone. */
    @Test
    void anOpenDeletionOfAnAccountHasNoAlarm() {
        add(account(user));
        Map<String, String> stateOf =
                Map.of("NEW", "PLANNED", "KEYS", "RUNNING", "LOGIN", "RUNNING");
        stateOf.forEach((step, state) -> {
            test.users.asUser(
                    user,
                    tx -> {
                        tx.update("DELETE FROM vault.deletion_task", Binder.NONE);
                        return tx.update(
                                ADD_ACCOUNT,
                                statement -> {
                                    statement.setString(1, step);
                                    statement.setString(2, state);
                                });
                    });

            assertEquals(List.of("delete_list_checked 1 0"), texts(), step);
        });
    }

    /** The look comes in the moment when the entry is written and the task is still open. */
    @Test
    void theEntryOfADeletionThatRunsNowHasNoAlarm() {
        UUID upload = test.upload(user, 1).upload().value();
        test.deleteNow(user, DeletionTarget.UPLOAD, upload);
        List<String> seen = new ArrayList<>();
        list.after = () -> seen.addAll(texts());

        test.run().round();

        assertEquals(List.of("delete_list_checked 1 0"), seen);
        assertEquals(List.of("LISTED DONE"), test.states(user));
    }

    /** The target is there in the first look, and then its last step is done. */
    @Test
    void aDeletionThatEndsDuringTheLookHasNoAlarm() {
        UUID upload = test.upload(user, 1).upload().value();
        addRecord(DeletionTarget.UPLOAD, upload);
        RestoreDao ending =
                new RestoreDao() {
                    @Override
                    public boolean isOpen(Tx tx, TaskRow target) {
                        // It has a transaction of its own, so it is another thread.
                        CompletableFuture.runAsync(
                                        () -> test.deleteNow(user, DeletionTarget.UPLOAD, upload))
                                .join();
                        return false;
                    }
                };

        assertEquals(List.of("delete_list_checked 1 0"), texts(watch(ending, () -> true)));
    }

    @Test
    void anOldMethodThatWaitsHasNoAlarm() {
        UUID method = addMethod();
        addRecord(DeletionTarget.UNLOCK_METHOD, method);
        test.plan(user, DeletionTarget.UNLOCK_METHOD, method);

        assertEquals(List.of("delete_list_checked 1 0"), texts());
    }

    @Test
    void aBadEntryHidesNoOtherOne() {
        UUID large = add("TEST");
        list.tooLarge = Optional.of(large);
        UUID entry = add(account(user));
        list.otherKeys = 1;

        assertEquals(
                List.of(
                        "delete_list_not_checked key_unknown",
                        alarm(DeletionTarget.ACCOUNT, entry),
                        "delete_list_not_checked entry_too_large " + large,
                        "delete_list_checked 2 1"),
                texts());

        list.tooLarge = Optional.empty();
        list.otherKeys = 0;
        assertEquals(
                List.of(
                        "delete_list_not_checked entry_not_valid " + large,
                        "delete_list_checked 2 1"),
                texts());
    }

    @Test
    void withoutAnAnswerOfS3ItLooksAgainSoon() {
        list.fault = Optional.of(StoreFault.UNREACHABLE);

        assertEquals(
                List.of("delete_list_not_checked unreachable"),
                look(Duration.ofHours(1)).stream().map(DeleteListWatchTest::text).toList());
    }

    /** Another instance works, or a person must look at the list of a restored database first. */
    @Test
    void withoutThePermissionToWorkItAsksNothing() {
        list.fault = Optional.of(StoreFault.UNREACHABLE);
        DeleteListWatch waiting = watch(new RestoreDao(), () -> false);

        List<JsonObject> lines =
                LogLines.of(() -> assertEquals(Duration.ofMinutes(1), waiting.look()));

        assertEquals(List.of(), lines);
    }

    private DeleteListWatch watch(RestoreDao restores, BooleanSupplier mayWork) {
        return new DeleteListWatch(
                test.worker(), restores, new RestoredTargetDao(), () -> list, mayWork);
    }

    private List<JsonObject> look(Duration next) {
        return LogLines.of(() -> assertEquals(next, watch.look()));
    }

    private List<String> texts() {
        return texts(watch);
    }

    private static List<String> texts(DeleteListWatch watch) {
        return LogLines.of(watch::look).stream().map(DeleteListWatchTest::text).toList();
    }

    private static String alarm(DeletionTarget target, UUID entry) {
        return "security_alarm false_delete_entry " + target + " " + entry;
    }

    /** The event and the values of its fields. */
    private static String text(JsonObject line) {
        StringBuilder text = new StringBuilder(line.getString("event"));
        for (String field :
                List.of("failureCode", "targetType", "entryId", "count", "withTarget")) {
            if (line.containsKey(field)) {
                text.append(' ').append(line.getValue(field));
            }
        }
        return text.toString();
    }

    private UUID addMethod() {
        UUID method = UUID.randomUUID();
        test.users.with(
                user,
                (tx, vault) ->
                        tx.update(
                                "INSERT INTO vault.unlock_method (id, vault_id, kind)"
                                        + " VALUES (?, ?, 'VAULT_CODE')",
                                statement -> {
                                    statement.setObject(1, method);
                                    statement.setObject(2, vault.id().value());
                                }));
        return method;
    }

    private UUID addRecord(DeletionTarget target, UUID id) {
        return add(
                RestoredPlan.entry(target)
                        .put("vaultId", test.users.load(user).id().value().toString())
                        .put("targetId", id.toString())
                        .encode());
    }

    private static String account(String sub) {
        return RestoredPlan.entry(DeletionTarget.ACCOUNT).put("sub", sub).encode();
    }

    private UUID add(String entry) {
        UUID name = UUID.randomUUID();
        list.add(DAY, name, entry.getBytes(StandardCharsets.UTF_8));
        return name;
    }
}
