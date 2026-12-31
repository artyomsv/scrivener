package docvault.service.storage;

import static docvault.service.storage.TestFiles.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.management.HotSpotDiagnosticMXBean;
import com.sun.management.HotSpotDiagnosticMXBean.ThreadDumpFormat;
import docvault.arch.Covers;
import docvault.service.storage.SilentStore.Way;
import docvault.service.storage.TestFiles.Owner;
import docvault.service.web.ErrorCode;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** L83: a storage that keeps the connection open and takes or gives nothing more. */
@Covers({"FR-21", "NFR-61"})
class SilentStorageTest {

    /** More than the buffers of a connection can take. */
    private static final long SIZE = 16 << 20;

    private static final Duration LIMIT = Duration.ofSeconds(2);

    /** Each connection that the client may have (docs/spec/05, section 4). */
    private static final int CONNECTIONS = 50;

    /** Only against a test that would never end. */
    private static final long PATIENCE = 60;

    /** The name of the thread that watches an upload. */
    private static final String WATCH = "storage-write";

    @TempDir Path folder;

    /**
     * Why the limit is an own one. The client has a limit of 10 s for each wait for an answer, and
     * it does not count here. The interrupt does nothing. Then L83 cuts the connection.
     */
    @Test
    void neitherAnInterruptNorTheLimitOfAnAnswerEndsAWrite() throws Exception {
        Duration limit = Duration.ofSeconds(14);
        Zeros content = new Zeros(SIZE);
        try (SilentStore server = new SilentStore(Way.TAKES_NOTHING);
                S3ObjectStore store = server.open(limit)) {
            FutureTask<ObjectStoreException> write =
                    new FutureTask<>(() -> faultOf(store, content));
            Thread writer = Thread.ofPlatform().daemon().start(write);
            content.awaitSilence();

            writer.interrupt();

            assertThrows(TimeoutException.class, () -> write.get(11, TimeUnit.SECONDS));
            assertTrue(content.given.get() < SIZE, "a part is left");
            write.get(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void moreSilentUploadsThanConnectionsKeepNoConnectionAndNoThread() throws Exception {
        try (SilentStore server = new SilentStore(Way.TAKES_NOTHING);
                S3ObjectStore store = server.open(LIMIT)) {
            List<Future<ObjectStoreException>> writes =
                    startAll(CONNECTIONS + 10, () -> faultOf(store, new Zeros(SIZE)));
            awaitWatches(true);
            for (Future<ObjectStoreException> write : writes) {
                assertEquals(StoreFault.UNREACHABLE, write.get(PATIENCE, TimeUnit.SECONDS).fault());
            }
            awaitWatches(false);

            server.go(Way.GOOD);
            for (Future<Void> write : startAll(CONNECTIONS, () -> put(store, new Zeros(SIZE)))) {
                write.get(PATIENCE, TimeUnit.SECONDS);
            }
        }
    }

    /** And not only when its limit is over. */
    @Test
    void theWatchEndsWithTheUpload() throws Exception {
        try (SilentStore server = new SilentStore(Way.GOOD);
                S3ObjectStore store = server.open(Duration.ofMinutes(10))) {
            put(store, new Zeros(SIZE));

            awaitWatches(false);
        }
    }

    /** The answer for the page, and the state for the clean-up. The next try is a good one. */
    @Test
    void theTryIsGivenUpAndTheNextOneIsStored() throws Exception {
        try (TestFiles test = new TestFiles();
                SilentStore server = new SilentStore(Way.TAKES_NOTHING);
                S3ObjectStore store = server.open(LIMIT)) {
            StoredObjects files = TestFiles.files(test.memory, test.memory.sql(), store);
            Owner owner = test.owner();

            assertRefused(ErrorCode.SERVICE_UNAVAILABLE, () -> write(files, owner));
            assertEquals(List.of("DELETE_PENDING f"), test.rows(owner));

            server.go(Way.GOOD);
            write(files, owner);
            assertEquals(List.of("DELETE_PENDING f", "STORED key 1"), test.rows(owner));
        }
    }

    private static ObjectId write(StoredObjects files, Owner owner) {
        return files.write(
                owner.vault().id(),
                owner.session(),
                TestFiles.file(owner, SIZE),
                new TestText(SIZE),
                TestFiles.NOTHING);
    }

    /** It takes 16 MiB in more than 6 s, and that is two times the limit. */
    @Test
    void aSlowStorageThatGoesOnIsNotCut() throws Exception {
        Duration limit = Duration.ofSeconds(3);
        try (SilentStore server = new SilentStore(Way.TAKES_SLOWLY);
                S3ObjectStore store = server.open(limit)) {
            Instant start = Instant.now();

            put(store, new Zeros(SIZE));

            assertTrue(Duration.between(start, Instant.now()).compareTo(limit) > 0);
        }
    }

    /** The person sends nothing for longer than the limit, at the start and in the middle. */
    @Test
    void theWaitForThePersonDoesNotCount() throws Exception {
        try (SilentStore server = new SilentStore(Way.GOOD);
                S3ObjectStore store = server.open(Duration.ofSeconds(1))) {
            put(store, new SlowZeros(SIZE, Duration.ofSeconds(3)));
        }
    }

    /** All connections wait at once. The limit is that of each wait for the storage, 10 s. */
    @Test
    void silentDownloadsEndAndKeepNoConnection() throws Exception {
        try (SilentStore server = new SilentStore(Way.STOPS_TO_GIVE);
                S3ObjectStore store = server.open(LIMIT)) {
            List<Future<ObjectStoreException>> reads =
                    startAll(CONNECTIONS, () -> faultOfARead(store));
            for (Future<ObjectStoreException> read : reads) {
                assertEquals(StoreFault.UNREACHABLE, read.get(PATIENCE, TimeUnit.SECONDS).fault());
            }

            server.go(Way.GOOD);
            for (Future<Void> read : startAll(CONNECTIONS, () -> readSlowly(store, 0))) {
                read.get(PATIENCE, TimeUnit.SECONDS);
            }
        }
    }

    /** The person takes nothing for longer than the 10 s, and then the rest. */
    @Test
    void aDownloadWaitsForASlowPerson() throws Exception {
        try (SilentStore server = new SilentStore(Way.GOOD);
                S3ObjectStore store = server.open(LIMIT)) {
            readSlowly(store, 12);
        }
    }

    private static Void readSlowly(S3ObjectStore store, long seconds) throws Exception {
        try (InputStream content = store.open(ObjectName.random(), SilentStore.FILE)) {
            assertEquals(0, content.read());
            Thread.sleep(Duration.ofSeconds(seconds));
            assertEquals(SilentStore.FILE - 1, content.transferTo(OutputStream.nullOutputStream()));
        }
        return null;
    }

    private static ObjectStoreException faultOfARead(S3ObjectStore store) throws IOException {
        try (InputStream content = store.open(ObjectName.random(), SilentStore.FILE)) {
            content.readNBytes(SilentStore.START);
            return assertThrows(ObjectStoreException.class, content::read);
        }
    }

    private static ObjectStoreException faultOf(S3ObjectStore store, InputStream content) {
        return assertThrows(ObjectStoreException.class, () -> put(store, content));
    }

    private static Void put(S3ObjectStore store, InputStream content) {
        store.put(ObjectName.random(), SIZE, content);
        return null;
    }

    /** Each on a thread of its own, as the requests of the service. */
    private static <T> List<Future<T>> startAll(int count, Callable<T> work) {
        ExecutorService threads =
                Executors.newFixedThreadPool(count, Thread.ofPlatform().daemon().factory());
        List<Future<T>> all = new ArrayList<>();
        for (int number = 0; number < count; number++) {
            all.add(threads.submit(work));
        }
        threads.shutdown();
        return all;
    }

    private void awaitWatches(boolean areThere) throws IOException, InterruptedException {
        Instant end = Instant.now().plusSeconds(PATIENCE);
        while (hasAWatch() != areThere) {
            assertFalse(Instant.now().isAfter(end), "a watch is there: " + !areThere);
            Thread.sleep(100);
        }
    }

    /** The other ways to list threads do not show the virtual ones. */
    private boolean hasAWatch() throws IOException {
        Path dump = Files.createTempDirectory(folder, "TEST-").resolve("threads");
        ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class)
                .dumpThreads(dump.toString(), ThreadDumpFormat.TEXT_PLAIN);
        return Files.readString(dump).contains("\"" + WATCH + "\"");
    }

    /** A content that costs no time. It counts what the client took. */
    private static final class Zeros extends InputStream {

        private final long size;
        private final AtomicLong given = new AtomicLong();

        Zeros(long size) {
            this.size = size;
        }

        @Override
        public int read() {
            return read(new byte[1], 0, 1) == -1 ? -1 : 0;
        }

        @Override
        public int read(byte[] target, int offset, int count) {
            int got = (int) Math.min(count, size - given.get());
            if (got == 0) {
                return -1;
            }
            Arrays.fill(target, offset, offset + got, (byte) 0);
            given.addAndGet(got);
            return got;
        }

        /** From then on the client waits for the storage. */
        void awaitSilence() throws InterruptedException {
            long before = -1;
            while (given.get() == 0 || given.get() != before) {
                before = given.get();
                Thread.sleep(500);
            }
        }
    }

    /** Waits before its first byte and once more in the middle. */
    private static final class SlowZeros extends FilterInputStream {

        private final Duration pause;
        private final long middle;
        private long given;
        private int pauses;

        SlowZeros(long size, Duration pause) {
            super(new Zeros(size));
            this.pause = pause;
            this.middle = size / 2;
        }

        @Override
        public int read(byte[] target, int offset, int count) throws IOException {
            if (given >= pauses * middle && pauses < 2) {
                pauses++;
                sleep();
            }
            int got = super.read(target, offset, count);
            given += Math.max(got, 0);
            return got;
        }

        private void sleep() {
            try {
                Thread.sleep(pause);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
