package docvault.service.document;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.account.TestUsers;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.vault.TestUnlock;
import io.netty.buffer.PoolArenaMetric;
import io.netty.buffer.PooledByteBufAllocator;
import io.netty.util.concurrent.SingleThreadEventExecutor;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.Context;
import io.vertx.core.Vertx;
import io.vertx.core.impl.ContextInternal;
import jakarta.inject.Inject;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-10"})
class DownloadTrialTest {

    private static final Path OUT = Path.of(System.getProperty("java.io.tmpdir"), "trial.txt");

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;

    private TestUsers users;
    private TestBrowser browser;
    private Ids ids;
    private final AtomicLong read = new AtomicLong();
    private final AtomicReference<Context> context = new AtomicReference<>();

    @BeforeEach
    void open() throws Exception {
        users = new TestUsers();
        browser = TestUnlock.openNew(users, users.add());
        ids = Originals.stored(browser, Originals.original(40_000_000));
    }

    @AfterEach
    void close() {
        storage.memory.reading = UnaryOperator.identity();
        TestPlaces.free(vaults);
        users.close();
    }

    @Test
    void measure() throws Exception {
        say(run("sh", "-c", "uname -r; nproc; sysctl net.ipv4.tcp_rmem net.ipv4.tcp_wmem"
                + " net.core.rmem_max net.core.wmem_max net.ipv4.tcp_moderate_rcvbuf"));
        String mode = String.valueOf(System.getenv("TRIAL_MODE"));
        for (int i = 0; i < 60; i++) {
            if (mode.equals("both")) {
                guarded("old-8", false);
            }
            guarded("new-8", true);
        }
    }

    private void guarded(String name, boolean paced) throws Exception {
        long start = System.nanoTime();
        try {
            one(name, paced, 8, false);
        } catch (IOException e) {
            say(name + " STUCK " + e + " on=" + PacedOutput.on);
            for (var thread : Thread.getAllStackTraces().entrySet()) {
                String name2 = thread.getKey().getName();
                if (name2.contains("vert.x") || name2.contains("executor")) {
                    say(name2 + " " + thread.getKey().getState() + " "
                            + Arrays.stream(thread.getValue()).limit(14).toList());
                }
            }
            say(run("ss", "-tna", "sport", "=", ":8443"));
        }
        say(name + " seconds " + (System.nanoTime() - start) / 1_000_000_000.0
                + " heap " + Runtime.getRuntime().totalMemory() + " max "
                + Runtime.getRuntime().maxMemory() + " free " + Runtime.getRuntime().freeMemory());
    }

    private void one(String name, boolean paced, int browsers, boolean held) throws Exception {
        PacedOutput.on = paced;
        read.set(0);
        context.set(null);
        CountDownLatch free = new CountDownLatch(held ? 1 : 0);
        storage.memory.reading = content -> {
            Context mine = Vertx.currentContext();
            if (held) {
                mine.runOnContext(ignored -> await(free));
            }
            context.set(mine);
            return counted(content);
        };
        long before = active();
        List<SlowDownload> downloads = new ArrayList<>();
        try {
            for (int i = 0; i < browsers; i++) {
                downloads.add(new SlowDownload(browser, Originals.pathOf(ids.document())));
            }
            long tasks = 0;
            long most = 0;
            long atWait = -1;
            long last = -1;
            long since = System.nanoTime();
            while (System.nanoTime() - since < 700_000_000L || read.get() == 0) {
                if (context.get() != null) {
                    tasks = Math.max(tasks, pending());
                }
                most = Math.max(most, active() - before);
                if (atWait < 0 && read.get() > 0 && waits()) {
                    atWait = read.get();
                }
                if (read.get() != last) {
                    last = read.get();
                    since = System.nanoTime();
                }
                Thread.sleep(1);
            }
            say(String.format("%s read=%d atFirstWait=%d mostTasks=%d nettyNow=%d nettyMost=%d %s",
                    name, last, atWait, tasks, active() - before, most, kernel()));
        } finally {
            free.countDown();
            for (SlowDownload download : downloads) {
                download.close();
            }
        }
        Thread.sleep(300);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private int pending() {
        return ((SingleThreadEventExecutor) ((ContextInternal) context.get()).nettyEventLoop())
                .pendingTasks();
    }

    private static boolean waits() {
        return Thread.getAllStackTraces().values().stream()
                .anyMatch(calls -> Arrays.stream(calls)
                        .anyMatch(call -> call.getMethodName().equals("awaitWriteable")));
    }

    private static long active() {
        return PooledByteBufAllocator.DEFAULT.metric().directArenas().stream()
                .mapToLong(PoolArenaMetric::numActiveBytes)
                .sum();
    }

    /** Bytes that wait in the sockets of the port 8443: sent queue of the service, unread of browser. */
    @SuppressWarnings("StringSplitter")
    private static String kernel() throws Exception {
        long unread = 0;
        long unsent = 0;
        for (String line : run("ss", "-tnH", "state", "established").split("\n")) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length < 4) {
                continue;
            }
            if (parts[2].endsWith(":8443")) {
                unsent += Long.parseLong(parts[1]);
            } else if (parts[3].endsWith(":8443")) {
                unread += Long.parseLong(parts[0]);
            }
        }
        return "unsent=" + unsent + " unread=" + unread;
    }

    private static String run(String... command) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String text = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        process.waitFor();
        return text;
    }

    private static void say(String text) throws IOException {
        Files.writeString(Path.of(OUT.toString()), text + "\n",
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
    }

    private InputStream counted(InputStream content) {
        return new FilterInputStream(content) {
            @Override
            public int read(byte[] target, int offset, int count) throws IOException {
                int got = super.read(target, offset, count);
                read.addAndGet(Math.max(got, 0));
                return got;
            }
        };
    }
}
