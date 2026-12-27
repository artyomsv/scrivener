package docvault.service.storage;

import static docvault.service.storage.TestFiles.assertRefused;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.PaddingFrame;
import docvault.crypto.Suite1;
import docvault.service.db.OneConnection;
import docvault.service.log.LogLines;
import docvault.service.storage.TestFiles.Owner;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The write in three steps, and a fault in each of them (docs/spec/02, section 12.2). */
@Covers({"FR-21", "NFR-01"})
class StoredObjectWriteTest {

    private static final long SIZE = 100_000;

    private final TestFiles test = new TestFiles();

    @AfterEach
    void close() {
        test.close();
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 1, 249, 3_000_000})
    void aFileComesBackAndTheStorageHoldsOnlyItsLockedForm(long size) throws IOException {
        Owner owner = test.owner();

        ObjectId id = test.write(owner, size);

        assertEquals(List.of("STORED key 1"), test.rows(owner));
        assertArrayEquals(new TestText(size).readAllBytes(), test.read(owner, id));
        ObjectName name = test.store.files.keySet().iterator().next();
        byte[] locked = test.store.files.get(name);
        assertNotEquals(id.value(), name.value());
        assertEquals(1, locked[0]);
        assertEquals(new Suite1().lockedStreamSize(PaddingFrame.sizeFor(size)), locked.length);
        assertFalse(text(locked).contains("TEST-0"));
    }

    @Test
    void twoFilesWithTheSameContentShareNothing() {
        Owner owner = test.owner();

        ObjectId first = test.write(owner, SIZE);
        ObjectId second = test.write(owner, SIZE);

        assertNotEquals(first, second);
        assertEquals(List.of("STORED key 1", "STORED key 1"), test.rows(owner));
        List<byte[]> files = List.copyOf(test.store.files.values());
        assertEquals(2, files.size());
        assertNotEquals(text(files.getFirst()), text(files.getLast()));
    }

    @Test
    void aClosedVaultReadsNothingAndAddsNoRow() {
        Owner owner = test.owner();
        test.memory.deleteSessions(owner.vault());

        // A read of this content would be another fault.
        assertRefused(
                ErrorCode.VAULT_LOCKED, () -> test.write(owner, SIZE, broken(), TestFiles.NOTHING));

        assertEquals(List.of(), test.rows(owner));
    }

    /** The caller knows what a wrong size means, so this fault keeps its name. */
    @Test
    void aBrokenContentKeepsItsNameAndLeavesNoFile() throws IOException {
        Owner owner = test.owner();

        for (InputStream content :
                List.of(new TestText(SIZE - 1), new TestText(SIZE + 1), broken())) {
            ObjectStoreException fault =
                    assertThrows(
                            ObjectStoreException.class,
                            () -> test.write(owner, SIZE, content, TestFiles.NOTHING));
            assertEquals(StoreFault.SOURCE_BROKEN, fault.fault());
        }

        String givenUp = "DELETE_PENDING f";
        assertEquals(List.of(givenUp, givenUp, givenUp), test.rows(owner));
        assertTrue(test.store.files.isEmpty());
    }

    /** The next try is a new file with a new row. */
    @ParameterizedTest
    @EnumSource(value = StoreFault.class, mode = EnumSource.Mode.EXCLUDE, names = "SOURCE_BROKEN")
    void aFaultOfTheStorageMeansNotNow(StoreFault fault) throws IOException {
        Owner owner = test.owner();
        test.store.fault = Optional.of(fault);

        Refusal refusal =
                assertRefused(ErrorCode.SERVICE_UNAVAILABLE, () -> test.write(owner, SIZE));

        assertEquals(fault.toString(), refusal.getCause().getMessage());
        assertEquals(List.of("DELETE_PENDING f"), test.rows(owner));
        test.store.fault = Optional.empty();
        assertEquals(SIZE, test.read(owner, test.write(owner, SIZE)).length);
        assertEquals(List.of("DELETE_PENDING f", "STORED key 1"), test.rows(owner));
    }

    @Test
    void aRefusedOwnerRecordTakesTheFileWithIt() {
        Owner owner = test.owner();

        assertRefused(
                ErrorCode.STATE_CONFLICT,
                () -> test.write(owner, SIZE, new TestText(SIZE), refusing(owner)));

        assertEquals(List.of("DELETE_PENDING f"), test.rows(owner));
    }

    /** The row stays for the purge, and the caller hears of the first fault. */
    @Test
    void aSecondFaultDoesNotHideTheFirstOne() {
        Owner owner = test.owner();
        OneConnection closed = new OneConnection();
        closed.close();
        StoredObjects files = TestFiles.files(test.memory, closed.of(() -> ""), new MemoryStore());

        List<JsonObject> lines =
                LogLines.of(() -> {
                    Refusal refusal =
                            assertRefused(
                                    ErrorCode.STATE_CONFLICT,
                                    () ->
                                            files.write(
                                                    owner.vault().id(),
                                                    owner.session(),
                                                    TestFiles.file(owner, 1),
                                                    new TestText(1),
                                                    refusing(owner)));
                    assertEquals(1, refusal.getSuppressed().length);
                });

        assertEquals(List.of("WRITING"), test.rows(owner));
        assertEquals(1, lines.size(), lines::toString);
        JsonObject line = lines.getFirst();
        assertEquals("WARN", line.getString("level"));
        assertEquals("object_give_up_failed", line.getString("event"));
        assertEquals(
                Set.of("ts", "level", "service", "version", "event", "errorClass", "errorAt"),
                line.fieldNames());
    }

    /** The row says it already, so the log needs no line. */
    @Test
    void aFileThatIsGivenUpHasNoLine() {
        Owner owner = test.owner();

        List<JsonObject> lines =
                LogLines.of(() ->
                        assertRefused(
                                ErrorCode.STATE_CONFLICT,
                                () ->
                                        test.write(
                                                owner, SIZE, new TestText(SIZE), refusing(owner))));

        assertEquals(List.of("DELETE_PENDING f"), test.rows(owner));
        assertEquals(List.of(), lines);
    }

    /** Each read fails, because it is closed. */
    private static InputStream broken() throws IOException {
        InputStream content = InputStream.nullInputStream();
        content.close();
        return content;
    }

    /** The last transaction has already set the state, and nothing of it may stay. */
    private static OwnerWork refusing(Owner owner) {
        return (tx, ref, vault, file) -> {
            assertEquals(1, TestFiles.complete(tx, owner));
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        };
    }

    private static String text(byte[] file) {
        return new String(file, StandardCharsets.ISO_8859_1);
    }
}
