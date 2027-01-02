package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.deletion.dao.TaskRow;
import docvault.service.log.ListHash;
import docvault.service.storage.DeleteListFile;
import docvault.service.storage.MemoryList;
import docvault.service.storage.ObjectStoreException;
import docvault.service.storage.StoreFault;
import docvault.service.vault.VaultId;
import io.vertx.core.json.JsonObject;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

/** T-OPS-21: one file that nobody understands stops all of the list (docs/spec/02, 14.3). */
@Covers("NFR-54")
class StoredDeleteListTest {

    private static final LocalDate DAY = LocalDate.of(1970, 1, 1);
    private static final String ID = "00000000-0000-4000-8000-000000000001";
    private static final String SUB = "00000000-0000-4000-8000-000000000002";

    private final MemoryList list = new MemoryList();

    @Test
    void eachEntryOfTheServiceIsRead() {
        for (DeletionTarget target :
                List.of(
                        DeletionTarget.ACCOUNT,
                        DeletionTarget.UPLOAD,
                        DeletionTarget.DOCUMENT,
                        DeletionTarget.UNLOCK_METHOD)) {
            boolean isAccount = target == DeletionTarget.ACCOUNT;
            UUID id = UUID.fromString(ID);
            TaskRow row =
                    new TaskRow(
                            UUID.randomUUID(),
                            SUB,
                            Optional.of(new VaultId(id)),
                            target,
                            isAccount ? null : id,
                            DeletionStep.ROWS);
            DeleteListEntry entry = new DeleteListEntry(new DeletionTask(row), Instant.EPOCH);

            StoredEntry read = StoredEntry.parse(row.id(), entry.json());

            assertEquals(target, read.what().target());
            assertEquals(isAccount ? Optional.of(SUB) : Optional.empty(), read.what().sub());
            assertEquals(isAccount ? Optional.empty() : Optional.of(id), read.what().targetId());
            assertFalse(read.toString().contains(SUB));
        }
    }

    @Test
    void eachChangeOfTheListGivesAnotherHash() {
        ListHash empty = hash();
        UUID first = add(upload().encode());
        ListHash one = hash();
        UUID second = add(upload().encode());
        ListHash two = hash();
        assertNotEquals(empty, one);
        assertNotEquals(one, two);
        assertEquals(two, hash());

        list.entries.put(second, upload().put("at", "1970-01-01T00:00:01Z").encode());
        assertNotEquals(two, hash());
        list.delete(new DeleteListFile(DAY, second));
        assertEquals(one, hash());

        list.delete(new DeleteListFile(DAY, first));
        list.add(DAY.plusDays(1), first, bytes(upload().encode()));
        assertNotEquals(one, hash(), "the same file on another day");
    }

    @ParameterizedTest
    @MethodSource("brokenEntries")
    void aBrokenEntryStopsAll(String entry) {
        add(upload().encode());
        UUID broken = add(entry);

        DeleteListException failure = assertRefused(DeleteListFault.ENTRY_NOT_VALID);

        assertEquals(Optional.of(broken), failure.entry());
        assertEquals("entry_not_valid", failure.getMessage());
        assertNull(failure.getCause(), "it can hold a part of the entry");
    }

    private static Stream<String> brokenEntries() {
        return Stream.of(
                "",
                "TEST",
                "[]",
                "null",
                "{}",
                upload().encode().substring(1),
                upload().putNull("at").encode(),
                upload().put("at", "TEST").encode(),
                upload().put("at", 0).encode(),
                upload().put("vaultId", "1-1-1-1-1").encode(),
                upload().put("targetId", "TEST").encode(),
                upload().put("sub", SUB).encode(),
                upload().put("other", "TEST").encode(),
                without(upload(), "vaultId"),
                without(upload(), "targetId"),
                without(account(), "sub"),
                account().put("sub", " ").encode(),
                account().put("sub", "TEST-sub").encode(),
                account().put("sub", SUB + "/TEST").encode(),
                account().put("sub", SUB + "\u0000").encode(),
                account().put("sub", "0000000A-0000-4000-8000-000000000002").encode(),
                account().put("vaultId", "TEST").encode(),
                account().put("targetId", ID).encode());
    }

    /** A newer version can have written it. Its record would stay, and nobody would know. */
    @ParameterizedTest
    @EnumSource(
            value = DeletionTarget.class,
            names = {"PERIOD", "AGENT_RUN", "FROZEN_FILING"})
    void aTargetWithoutStepsStopsAll(DeletionTarget target) {
        add(upload().encode());
        UUID unknown = add(upload().put("targetType", target.name()).encode());

        assertEquals(Optional.of(unknown), assertRefused(DeleteListFault.TARGET_UNKNOWN).entry());
    }

    @Test
    void anUnknownWordStopsAll() {
        UUID unknown = add(upload().put("targetType", "TEST").put("more", 1).encode());

        assertEquals(Optional.of(unknown), assertRefused(DeleteListFault.TARGET_UNKNOWN).entry());
    }

    @Test
    void aFileThatIsTooLargeStopsAll() {
        UUID large = add(upload().encode());
        list.tooLarge = Optional.of(large);

        assertEquals(Optional.of(large), assertRefused(DeleteListFault.ENTRY_TOO_LARGE).entry());
    }

    @Test
    void aKeyOfAnotherFormStopsAll() {
        add(upload().encode());
        list.otherKeys = 1;

        assertRefused(DeleteListFault.KEY_UNKNOWN);
    }

    /** It asks for no file then, so the files of this test need no content. */
    @Test
    void tooManyFilesStopAll() {
        for (int number = 0; number <= StoredDeleteList.MOST_FILES; number++) {
            list.files.add(new DeleteListFile(DAY, new UUID(0, number)));
        }

        assertRefused(DeleteListFault.TOO_MANY_FILES);
    }

    @Test
    void aFileThatWentBetweenTheTwoQuestionsStopsAll() {
        list.entries.remove(add(upload().encode()));

        assertRefused(DeleteListFault.LIST_CHANGED);
    }

    @Test
    void aFaultOfS3KeepsItsName() {
        list.fault = Optional.of(StoreFault.ACCESS_DENIED);

        ObjectStoreException failure =
                assertThrows(ObjectStoreException.class, () -> StoredDeleteList.read(list));
        assertEquals(StoreFault.ACCESS_DENIED, failure.fault());
    }

    private DeleteListException assertRefused(DeleteListFault fault) {
        DeleteListException failure =
                assertThrows(DeleteListException.class, () -> StoredDeleteList.read(list));
        assertEquals(fault, failure.fault());
        return failure;
    }

    private ListHash hash() {
        return StoredDeleteList.read(list).hash();
    }

    private UUID add(String entry) {
        UUID name = UUID.randomUUID();
        list.add(DAY, name, bytes(entry));
        return name;
    }

    private static JsonObject upload() {
        return RestoredPlan.entry(DeletionTarget.UPLOAD).put("vaultId", ID).put("targetId", ID);
    }

    private static JsonObject account() {
        return RestoredPlan.entry(DeletionTarget.ACCOUNT).put("sub", SUB);
    }

    private static String without(JsonObject entry, String field) {
        entry.remove(field);
        return entry.encode();
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
