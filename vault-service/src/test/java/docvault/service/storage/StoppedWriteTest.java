package docvault.service.storage;

import static docvault.service.storage.TestFiles.assertRefused;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.storage.StoppedWrite.Stop;
import docvault.service.storage.TestFiles.Owner;
import docvault.service.web.ErrorCode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The process ends between two steps of a write, with the real storage and the real database
 * (docs/spec/02, section 12.2). There is never a complete row without its file and its key.
 */
@Covers({"FR-21", "NFR-01"})
class StoppedWriteTest {

    private static final String OBJECT =
            "SELECT id, object_name FROM vault.stored_object WHERE owner_id = ?";

    /** The IDs of the only file of a record. */
    private record Row(ObjectId id, ObjectName name) {}

    private static TestObjectStore server;
    private static S3ObjectStore store;

    @TempDir Path folder;

    private final TestFiles test = new TestFiles();
    private final PoolSettings database = new PoolSettings();

    @BeforeAll
    static void start() {
        server = TestObjectStore.start();
        store = server.open(TestObjectStore.VAULT);
    }

    @AfterAll
    static void stop() {
        store.close();
        server.close();
    }

    @AfterEach
    void close() {
        database.stop();
        test.close();
    }

    @ParameterizedTest
    @CsvSource({
        "AFTER_ROW, WRITING, false",
        "IN_CONTENT, WRITING, false",
        "AFTER_OBJECT, WRITING, true",
        "IN_LAST_TRANSACTION, WRITING, true",
        "AFTER_LAST_TRANSACTION, STORED key 1, true"
    })
    void aStopLeavesNoCompleteRowWithoutItsFile(Stop stop, String state, boolean isInStorage)
            throws IOException, InterruptedException {
        Owner owner = test.owner();

        runUntil(stop, owner);

        assertEquals(List.of(state), test.rows(owner));
        Row row = row(owner);
        assertEquals(isInStorage, isInStorage(row.name()));
        if (state.equals("WRITING")) {
            // Its data key was only in the memory of the process, so the file opens for nobody.
            StoredObjects files = TestFiles.files(test.memory, test.memory.sql(), store);
            assertRefused(
                    ErrorCode.NOT_FOUND,
                    () -> files.open(owner.vault().id(), owner.session(), row.id()));
        }
    }

    /** The same way without a stop. */
    @Test
    void aFileComesBackFromTheRealStorage() throws IOException {
        Owner owner = test.owner();
        StoredObjects files = TestFiles.files(test.memory, test.memory.sql(), store);

        ObjectId id =
                files.write(
                        owner.vault().id(),
                        owner.session(),
                        TestFiles.file(owner, StoppedWrite.BYTES),
                        new TestText(StoppedWrite.BYTES),
                        TestFiles.NOTHING);

        assertTrue(isInStorage(row(owner).name()));
        try (InputStream content = files.open(owner.vault().id(), owner.session(), id)) {
            assertArrayEquals(
                    new TestText(StoppedWrite.BYTES).readAllBytes(), content.readAllBytes());
        }
    }

    private Row row(Owner owner) {
        return test.memory.users.asUser(
                test.memory.userOf(owner.vault()),
                tx ->
                        tx.one(
                                        OBJECT,
                                        statement -> statement.setObject(1, owner.record()),
                                        found ->
                                                new Row(
                                                        new ObjectId(
                                                                found.getObject(1, UUID.class)),
                                                        new ObjectName(
                                                                found.getObject(2, UUID.class))))
                                .orElseThrow());
    }

    /** S3 takes a file only as a whole, so a part of it is not there. */
    private static boolean isInStorage(ObjectName name) throws IOException {
        long size = LockingInputStream.sizeFor(StoppedWrite.BYTES);
        try (InputStream content = store.open(name, size)) {
            assertEquals(size, content.readAllBytes().length);
            return true;
        } catch (ObjectStoreException e) {
            assertEquals(StoreFault.NO_SUCH_OBJECT, e.fault());
            return false;
        }
    }

    private void runUntil(Stop stop, Owner owner) throws IOException, InterruptedException {
        List<String> command =
                new ArrayList<>(
                        List.of(
                                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                                "-Xmx128m",
                                StoppedWrite.class.getName(),
                                stop.name(),
                                test.memory.userOf(owner.vault()),
                                owner.record().toString(),
                                server.host(),
                                server.ca().toString(),
                                server.appKey().name()));
        database.start().forEach((name, value) -> command.add(name + "=" + value));
        // nosemgrep: command-injection-process-builder a test starts its own class without a shell
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.environment().put("CLASSPATH", System.getProperty("java.class.path"));
        builder.environment().put(StoppedWrite.SECRET, server.appKey().secret());
        Path output = folder.resolve("output.txt");
        Process process = builder.redirectErrorStream(true).redirectOutput(output.toFile()).start();
        try {
            assertTrue(process.waitFor(2, TimeUnit.MINUTES), "The process did not end");
        } finally {
            process.destroyForcibly().onExit().join();
        }
        String text = Files.readString(output, StandardCharsets.UTF_8);
        assertEquals(StoppedWrite.EXIT_CODE, process.exitValue(), text);
    }
}
