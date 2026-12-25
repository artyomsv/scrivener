package docvault.service.ops;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * What the Linux kernel says about this process, as it writes it. It decides nothing. A text is
 * empty when its file cannot be read, and then the rules in {@link HostRules} refuse the start.
 *
 * @param mounts each mount that this process sees
 * @param swapLimit how much swap the container may use
 * @param memory the memory of the whole computer
 * @param limits the limits of this process
 * @param corePattern where the kernel puts a core dump, with the line end of its file
 */
record HostState(
        String mounts, String swapLimit, String memory, String limits, String corePattern) {

    /** The line of version 2 in /proc/self/cgroup. The path of the group comes after it. */
    private static final String GROUP = "0::/";

    /** The root is "/", or a folder with planted files in a test. */
    static HostState below(Path root) {
        Path process = root.resolve("proc/self");
        return new HostState(
                read(process.resolve("mountinfo")),
                swapLimit(root),
                read(root.resolve("proc/meminfo")),
                read(process.resolve("limits")),
                read(root.resolve("proc/sys/kernel/core_pattern")));
    }

    private static String swapLimit(Path root) {
        Path groups = root.resolve("sys/fs/cgroup");
        return read(root.resolve("proc/self/cgroup"))
                .lines()
                .filter(line -> line.startsWith(GROUP))
                .map(line -> groups.resolve(line.substring(GROUP.length())))
                .map(group -> read(group.resolve("memory.swap.max")).strip())
                .findFirst()
                .orElse("");
    }

    /** Each byte is a character here, because the name of a mount can have any bytes. */
    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            return "";
        }
    }
}
