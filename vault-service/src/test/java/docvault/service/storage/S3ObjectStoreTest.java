package docvault.service.storage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectVersionsResponse;

/** The client against SeaweedFS, with the rights that the app has in the local stack. */
@Covers({"FR-21", "NFR-61"})
class S3ObjectStoreTest {

    private static final int MIB = 1024 * 1024;

    private static TestObjectStore server;
    private static S3ObjectStore store;

    @TempDir Path folder;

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

    /** More than one part of the network, and no even number. */
    @Test
    void aFileComesBackAsItWas() throws IOException {
        int length = 3 * MIB + 1;
        ObjectName name = write(store, length);

        try (InputStream content = store.open(name, length)) {
            assertArrayEquals(new TestText(length).readAllBytes(), content.readAllBytes());
            assertEquals(-1, content.read());
        }
    }

    @Test
    void theServerKnowsOnlyTheNameAndTheLength() {
        ObjectName name = write(store, 1);
        String key = "o/" + name;

        HeadObjectResponse head =
                server.admin()
                        .headObject(request -> request.bucket(TestObjectStore.VAULT).key(key));

        assertEquals("application/octet-stream", head.contentType());
        assertTrue(head.metadata().isEmpty(), head.metadata()::toString);
        assertTrue(
                server.admin()
                        .getObjectTagging(request -> request.bucket(TestObjectStore.VAULT).key(key))
                        .tagSet()
                        .isEmpty());
    }

    @Test
    void aFileAboveTheLimitIsRefused() throws IOException {
        ObjectName name = write(store, 100);

        assertFault(StoreFault.TOO_LARGE, () -> store.open(name, 99));
        try (InputStream content = store.open(name, 100)) {
            assertEquals(100, content.readAllBytes().length);
        }
    }

    @Test
    void theFaultsOfTheRealServerHaveTheirNames() {
        ObjectName missing = ObjectName.random();
        StorageKey wrong = new StorageKey(server.appKey().name(), "TEST-wrong");

        assertFault(StoreFault.NO_SUCH_OBJECT, () -> store.open(missing, 1));
        try (S3ObjectStore other = server.open(TestObjectStore.FORBIDDEN);
                S3ObjectStore stranger = server.open(TestObjectStore.VAULT, wrong)) {
            assertFault(StoreFault.ACCESS_DENIED, () -> write(other, 1));
            assertFault(StoreFault.ACCESS_DENIED, () -> write(stranger, 1));
        }
    }

    @Test
    void aBrokenStreamLeavesNoFile() {
        for (long real : List.of(2L * MIB - 1, 2L * MIB + 1)) {
            ObjectName name = ObjectName.random();

            assertFault(
                    StoreFault.SOURCE_BROKEN, () -> store.put(name, 2 * MIB, new TestText(real)));
            assertFault(StoreFault.NO_SUCH_OBJECT, () -> store.open(name, 4 * MIB));
        }
    }

    @Test
    void aDeletedFileIsGoneAndItsNeighbourStays() throws IOException {
        ObjectName deleted = write(store, 10);
        ObjectName neighbour = write(store, 10);

        store.deleteAllVersions(deleted);
        store.deleteAllVersions(deleted);

        assertFault(StoreFault.NO_SUCH_OBJECT, () -> store.open(deleted, 10));
        store.open(neighbour, 10).close();
    }

    /** Some hosts force versions. Then a normal deletion only hides the file. */
    @Test
    void noVersionIsLeftInABucketWithVersions() {
        try (S3ObjectStore versions = server.open(TestObjectStore.WITH_VERSIONS)) {
            ObjectName name = write(versions, 10);
            ObjectName neighbour = write(versions, 10);
            versions.put(name, 11, new TestText(11));
            server.admin()
                    .deleteObject(request ->
                            request.bucket(TestObjectStore.WITH_VERSIONS).key("o/" + name));
            assertFault(StoreFault.NO_SUCH_OBJECT, () -> versions.open(name, 11));
            assertEquals(3, versionsOf(name));

            versions.deleteAllVersions(name);

            assertEquals(0, versionsOf(name));
            assertEquals(1, versionsOf(neighbour));
        }
    }

    private static int versionsOf(ObjectName name) {
        ListObjectVersionsResponse all =
                server.admin()
                        .listObjectVersions(request ->
                                request.bucket(TestObjectStore.WITH_VERSIONS).prefix("o/" + name));
        return all.versions().size() + all.deleteMarkers().size();
    }

    /** The planted key sorts between the names, so it takes a place in a page of the server. */
    @Test
    void theListGivesEachNameOnceAndInOrder() {
        try (S3ObjectStore lists = server.open(TestObjectStore.FOR_LISTS)) {
            assertEquals(List.of(), lists.list(Optional.empty(), 10));
            server.admin()
                    .putObject(
                            request ->
                                    request.bucket(TestObjectStore.FOR_LISTS).key("o/TEST-other"),
                            RequestBody.fromString("TEST-"));
            List<ObjectName> written =
                    IntStream.range(0, 9)
                            .mapToObj(number -> write(lists, 1))
                            .sorted(Comparator.comparing(ObjectName::toString))
                            .toList();

            List<ObjectName> first = lists.list(Optional.empty(), 4);
            List<ObjectName> second = lists.list(Optional.of(first.getLast()), 4);
            List<ObjectName> third = lists.list(Optional.of(second.getLast()), 4);

            assertEquals(4, first.size());
            assertEquals(4, second.size());
            assertEquals(written, Stream.of(first, second, third).flatMap(List::stream).toList());
            assertEquals(List.of(), lists.list(Optional.of(third.getLast()), 4));
            assertAllAreListed(lists.fileList(), written);
        }
    }

    /** Ten keys in pages of four, and one of them has another form. */
    private static void assertAllAreListed(FileList files, List<ObjectName> written) {
        List<ListedFile> listed = new ArrayList<>();
        List<Integer> sizes = new ArrayList<>();
        files.visit(
                4,
                page -> {
                    sizes.add(page.size());
                    return listed.addAll(page);
                });

        assertEquals(List.of(4, 4, 2), sizes);
        assertEquals(
                written, listed.stream().map(ListedFile::name).flatMap(Optional::stream).toList());
        Instant hourAgo = Instant.now().minus(Duration.ofHours(1));
        assertTrue(listed.stream().allMatch(file -> file.changed().isAfter(hourAgo)));
        assertTrue(files.isThere(written.getFirst()));
        assertFalse(files.isThere(ObjectName.random()));
    }

    /** In a wrong bucket, each file would look like one without a row. */
    @Test
    void aWrongBucketIsNotListed() {
        try (S3ObjectStore wrong = server.openWrong(TestObjectStore.VAULT)) {
            assertFault(StoreFault.WRONG_BUCKET, () -> wrong.fileList().visit(4, page -> true));
        }
    }

    /** The client has 50 connections. With a leak, the last calls get none. */
    @Test
    void anEarlyEndGivesTheConnectionBack() throws IOException {
        ObjectName name = write(store, MIB);

        for (int call = 0; call < 60; call++) {
            try (InputStream content = store.open(name, MIB)) {
                assertEquals('T', content.read());
            }
        }
    }

    /** L11 with a heap of 64 MB. The second run shows that this heap cannot hold the file. */
    @Test
    void aLargeFileNeedsLittleMemory() throws IOException, InterruptedException {
        assertEquals("", runWithSmallHeap(LargeFile.IN_PARTS));
        assertEquals("exit code 3", runWithSmallHeap(LargeFile.WHOLE).lines().findFirst().get());
    }

    /** An empty text, or the exit code and all that the process wrote. */
    private String runWithSmallHeap(String way) throws IOException, InterruptedException {
        List<String> command =
                List.of(
                        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-Xmx64m",
                        "-XX:+ExitOnOutOfMemoryError",
                        LargeFile.class.getName(),
                        server.host(),
                        server.ca().toString(),
                        server.appKey().name(),
                        way);
        // nosemgrep: command-injection-process-builder a test starts its own class without a shell
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.environment().put("CLASSPATH", System.getProperty("java.class.path"));
        builder.environment().put(LargeFile.SECRET, server.appKey().secret());
        Path output = folder.resolve(way + ".txt");
        Process process = builder.redirectErrorStream(true).redirectOutput(output.toFile()).start();
        try {
            assertTrue(process.waitFor(2, TimeUnit.MINUTES), "The process did not end");
        } finally {
            process.destroyForcibly().onExit().join();
        }
        return process.exitValue() == 0
                ? ""
                : "exit code "
                        + process.exitValue()
                        + "\n"
                        + Files.readString(output, StandardCharsets.UTF_8);
    }

    private static ObjectName write(S3ObjectStore target, long length) {
        ObjectName name = ObjectName.random();
        target.put(name, length, new TestText(length));
        return name;
    }

    private static void assertFault(StoreFault expected, Executable call) {
        assertEquals(expected, assertThrows(ObjectStoreException.class, call).fault());
    }
}
