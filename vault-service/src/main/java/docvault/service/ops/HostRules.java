package docvault.service.ops;

import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The start checks 8 to 10 as pure functions (docs/spec/09, section 13). True means: the start goes
 * on. What cannot be read is refused.
 */
final class HostRules {

    /** One line of /proc/self/mountinfo. The fields before the dash can be more or fewer. */
    private static final Pattern MOUNT =
            Pattern.compile(
                    "\\d+ \\d+ \\S+ \\S+ (?<place>\\S+) (?<options>\\S+)(?: \\S+)*? - "
                            + "(?<type>\\S+) \\S* (?<diskOptions>\\S+)");

    private static final Pattern NO_SWAP = Pattern.compile("(?m)^SwapTotal:\\s+0 kB$");

    private static final Pattern CORE_LIMIT =
            Pattern.compile("(?m)^Max core file size\\s+(?<soft>\\S+)\\s+(?<hard>\\S+)");

    /** The kernel starts one of these programs, and it reads nothing. */
    private static final Pattern DROPS_DUMPS =
            Pattern.compile("\\|(?:/usr)?/bin/(?:false|true)(?: .*)?\\n?");

    private HostRules() {}

    private record Mount(String place, List<String> options, String type) {}

    static boolean isDiskClosed(HostState host) {
        List<Mount> mounts = mounts(host.mounts());
        return areAll(mounts, "/", mount -> mount.options().contains("ro"))
                && areAll(mounts, "/tmp", mount -> mount.type().equals("tmpfs"));
    }

    /** A place without a mount is a part of another disk. With two, the order does not decide. */
    private static boolean areAll(List<Mount> mounts, String place, Predicate<Mount> good) {
        List<Mount> here = mounts.stream().filter(mount -> mount.place().equals(place)).toList();
        return !here.isEmpty() && here.stream().allMatch(good);
    }

    private static List<Mount> mounts(String text) {
        return text.lines()
                .map(MOUNT::matcher)
                .filter(Matcher::matches)
                .map(line ->
                        new Mount(
                                line.group("place"),
                                Arrays.asList(
                                        (line.group("options") + "," + line.group("diskOptions"))
                                                .split(",", -1)),
                                line.group("type")))
                .toList();
    }

    static boolean isSwapOff(HostState host) {
        return host.swapLimit().equals("0") || NO_SWAP.matcher(host.memory()).find();
    }

    /**
     * The limit 1 is a special value: the kernel gives no dump to a program. The limit 0 stops only
     * a dump into a file. No limit stops a dump that goes to a socket ("@").
     */
    static boolean isCoreDumpOff(HostState host) {
        String pattern = host.corePattern();
        if (DROPS_DUMPS.matcher(pattern).matches()) {
            return true;
        }
        Matcher limit = CORE_LIMIT.matcher(host.limits());
        if (pattern.isEmpty()
                || pattern.startsWith("@")
                || !limit.find()
                || !limit.group("soft").equals(limit.group("hard"))) {
            return false;
        }
        return limit.group("soft").equals("1")
                || (limit.group("soft").equals("0") && !pattern.startsWith("|"));
    }
}
