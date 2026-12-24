package docvault.service.ops;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T-OPS-01: a good case and faults for the start checks 8 to 10, and how they read the kernel. */
@Covers("NFR-21")
class HostRulesTest {

    private static final String CLOSED_ROOT =
            "600 500 0:50 / / ro,relatime master:1 - overlay overlay rw,lowerdir=/TEST\n";
    private static final String OPEN_ROOT =
            "600 500 0:50 / / rw,relatime - overlay overlay rw,lowerdir=/TEST-ro\n";
    private static final String MEMORY_TMP =
            "601 600 0:60 / /tmp rw,nosuid,noexec - tmpfs tmpfs rw,size=65536k\n";
    private static final String DISK_TMP =
            "601 600 8:1 /TEST /tmp rw,relatime master:1 shared:2 - ext4 /dev/TEST rw\n";
    private static final String OTHER =
            """
            602 600 0:61 / /proc rw,nosuid - proc proc rw
            603 600 8:1 /TEST /run/TEST ro - ext4 /dev/TEST rw
            """;

    @TempDir Path folder;

    @Test
    void aClosedRootAndATmpInMemoryAreGood() {
        assertTrue(isDiskClosed(CLOSED_ROOT + OTHER + MEMORY_TMP));
        assertTrue(isDiskClosed("1 0 8:1 / / rw - ext4 /dev/TEST ro\n" + MEMORY_TMP));
        assertTrue(isDiskClosed(CLOSED_ROOT + "601 600 0:60 / /tmp rw - tmpfs  rw\n"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                OPEN_ROOT + MEMORY_TMP,
                CLOSED_ROOT + DISK_TMP,
                CLOSED_ROOT + OTHER,
                MEMORY_TMP,
                CLOSED_ROOT + OPEN_ROOT + MEMORY_TMP,
                OPEN_ROOT + CLOSED_ROOT + MEMORY_TMP,
                CLOSED_ROOT + MEMORY_TMP + DISK_TMP,
                CLOSED_ROOT + "601 600 0:60 / /tmp/TEST rw - tmpfs tmpfs rw\n",
                "TEST",
                ""
            })
    void aWritableDiskIsRefused(String mounts) {
        assertFalse(isDiskClosed(mounts));
    }

    @ParameterizedTest
    @CsvSource({
        "0, 4194300, true",
        "max, 0, true",
        "'', 0, true",
        "max, 4194300, false",
        "4096, 4194300, false",
        "'', 4194300, false",
        "max, 10, false"
    })
    void swapIsOffForThisProcessOrOnTheHost(String limit, String total, boolean good) {
        String memory =
                "MemTotal:       16000000 kB\nSwapCached:            0 kB\nSwapTotal:       "
                        + total
                        + " kB\nSwapFree:              0 kB\n";

        assertEquals(good, HostRules.isSwapOff(new HostState("", limit, memory, "", "")));
        assertFalse(HostRules.isSwapOff(new HostState("", "max", "", "", "")));
    }

    @ParameterizedTest
    @CsvSource({
        "1, 1, core, true",
        "1, 1, |/TEST/program %P, true",
        "1, 1, '', true",
        "0, 0, core, true",
        "0, 0, /TEST/core.%p, true",
        "unlimited, unlimited, |/bin/false, true",
        "0, 0, |/usr/bin/true %P, true",
        "0, 0, |/TEST/program %P, false",
        "0, 0, |/bin/false-TEST, false",
        "0, 0, |/bin/sh /bin/false, false",
        "1, 1, @/TEST/socket, false",
        "0, 0, @@/TEST/socket, false",
        "1, unlimited, core, false",
        "0, 1, core, false",
        "2, 2, core, false",
        "unlimited, unlimited, core, false"
    })
    void onlyTheRightLimitStopsACoreDump(String soft, String hard, String pattern, boolean good) {
        assertEquals(good, isCoreDumpOff(limits(soft, hard), pattern + "\n"));
    }

    @Test
    void withoutTheLimitOrThePatternTheStartIsRefused() {
        assertFalse(isCoreDumpOff("", "core\n"));
        assertFalse(isCoreDumpOff("Max open files 1 1 files\n", "core\n"));
        assertFalse(isCoreDumpOff(limits("1", "1"), ""));
    }

    @Test
    void theReaderFindsEachFile() throws IOException {
        write("proc/self/mountinfo", CLOSED_ROOT + MEMORY_TMP);
        write("proc/self/cgroup", "0::/\n");
        write("sys/fs/cgroup/memory.swap.max", "0\n");
        write("proc/meminfo", "SwapTotal:       4194300 kB\n");
        write("proc/self/limits", limits("1", "1"));
        write("proc/sys/kernel/core_pattern", "|/TEST/program\n");

        HostState host = HostState.below(folder);

        assertEquals(
                new HostState(
                        CLOSED_ROOT + MEMORY_TMP,
                        "0",
                        "SwapTotal:       4194300 kB\n",
                        limits("1", "1"),
                        "|/TEST/program\n"),
                host);
        assertTrue(HostRules.isDiskClosed(host));
        assertTrue(HostRules.isSwapOff(host));
        assertTrue(HostRules.isCoreDumpOff(host));
    }

    @Test
    void theSwapLimitIsTheOneOfItsOwnGroup() throws IOException {
        write("sys/fs/cgroup/memory.swap.max", "0\n");
        write("sys/fs/cgroup/TEST.slice/TEST.scope/memory.swap.max", "max\n");

        write("proc/self/cgroup", "1:name=TEST:/\n0::/TEST.slice/TEST.scope\n");
        assertEquals("max", HostState.below(folder).swapLimit());
        write("proc/self/cgroup", "0::/TEST-other\n");
        assertEquals("", HostState.below(folder).swapLimit());
        write("proc/self/cgroup", "4:memory:/\n");
        assertEquals("", HostState.below(folder).swapLimit());
    }

    @Test
    void withoutAnyFileEachRuleRefuses() {
        HostState host = HostState.below(folder);

        assertEquals(new HostState("", "", "", "", ""), host);
        assertFalse(HostRules.isDiskClosed(host));
        assertFalse(HostRules.isSwapOff(host));
        assertFalse(HostRules.isCoreDumpOff(host));
    }

    private void write(String name, String text) throws IOException {
        Path file = folder.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private static boolean isDiskClosed(String mounts) {
        return HostRules.isDiskClosed(new HostState(mounts, "", "", "", ""));
    }

    private static boolean isCoreDumpOff(String limits, String pattern) {
        return HostRules.isCoreDumpOff(new HostState("", "", "", limits, pattern));
    }

    private static String limits(String soft, String hard) {
        return """
        Limit                     Soft Limit           Hard Limit           Units
        Max stack size            8388608              unlimited            bytes
        Max core file size        %-20s %-20s bytes
        Max open files            1048576              1048576              files
        """
                .formatted(soft, hard);
    }
}
