package docvault.job.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/** Writes each limit as README, section 14 writes it, and compares the two. */
class JobLimitsTest {

    /** The numbers between L30 and L59 that part 04, section 22 does not name. */
    private static final Set<String> NOT_OF_THE_JOBS = Set.of("L50", "L55", "L56", "L57", "L58");

    @Test
    void theLimitsAreThoseOfTheSpecification() throws IOException {
        Map<String, String> expected = new TreeMap<>();
        SpecTable.rows(SpecTable.read("README.md"), "## 14. Limits", "| No. |").stream()
                .filter(row -> row.getFirst().matches("L[345]\\d"))
                .filter(row -> !NOT_OF_THE_JOBS.contains(row.getFirst()))
                // L53 has more sentences after its value.
                .forEach(row -> expected.put(row.getFirst(), row.get(2).split("\\. ", -1)[0]));
        Map<String, String> actual = new TreeMap<>(limitsOfTheRunner());
        actual.putAll(limitsOfTheContainers());
        actual.putAll(limitsOfTheData());

        assertEquals(expected, actual);
    }

    private static Map<String, String> limitsOfTheRunner() {
        return Map.ofEntries(
                Map.entry("L31", minutes(JobLimits.MAX_RUN) + " min"),
                Map.entry("L32", "every " + seconds(JobLimits.RUNNER_POLL) + " s"),
                Map.entry(
                        "L33",
                        seconds(JobLimits.HEARTBEAT) + " s / " + seconds(JobLimits.LEASE) + " s"),
                Map.entry("L34", minutes(JobLimits.TOKEN_LIFE) + " min"),
                Map.entry(
                        "L35",
                        JobLimits.MAX_TRIES
                                + " / "
                                + seconds(JobLimits.FIRST_PAUSE)
                                + " s, then "
                                + minutes(JobLimits.NEXT_PAUSE)
                                + " min"),
                Map.entry("L36", JobLimits.UNITS_PER_RUNNER + " / " + JobLimits.UNITS_PER_VAULT),
                Map.entry(
                        "L40",
                        "max "
                                + number(JobLimits.MAX_SIGNATURE_AGE.toMillis() / 86_400_000.0)
                                + " days"),
                Map.entry("L42", minutes(JobLimits.START_TIMEOUT) + " min"),
                Map.entry(
                        "L49",
                        JobLimits.PROBE_ROUNDS
                                + " rounds, max "
                                + seconds(JobLimits.PROBE_DEADLINE)
                                + " s"));
    }

    private static Map<String, String> limitsOfTheContainers() {
        return Map.ofEntries(
                Map.entry(
                        "L38",
                        cpus(JobLimits.DOCPROC_NANO_CPUS)
                                + ", "
                                + gib(JobLimits.DOCPROC_MEMORY_BYTES)
                                + ", "
                                + JobLimits.DOCPROC_PROCESSES
                                + " processes"),
                Map.entry(
                        "L39",
                        cpus(JobLimits.AGENT_NANO_CPUS)
                                + ", "
                                + gib(JobLimits.AGENT_MEMORY_BYTES)
                                + " / "
                                + cpus(JobLimits.GATEWAY_NANO_CPUS)
                                + ", "
                                + mib(JobLimits.GATEWAY_MEMORY_BYTES)));
    }

    private static Map<String, String> limitsOfTheData() {
        return Map.ofEntries(
                Map.entry("L30", "" + JobLimits.PAGES_PER_OCR_JOB),
                Map.entry("L37", number(JobLimits.MAX_RESULT_BYTES / 1e6) + " MB"),
                Map.entry("L41", mib(JobLimits.MAX_PACKET_BYTES)),
                Map.entry("L43", "" + JobLimits.MAX_OUTPUTS),
                Map.entry("L44", mib(JobLimits.MAX_RESULT_BODY_BYTES)),
                Map.entry(
                        "L45",
                        minutes(JobLimits.AI_TIMEOUT)
                                + " min / "
                                + mib(JobLimits.MAX_AI_ANSWER_BYTES)),
                Map.entry("L46", seconds(JobLimits.PAGE_TIMEOUT) + " s"),
                Map.entry("L47", number(JobLimits.MAX_PAGE_PIXELS / 1e6) + " million"),
                Map.entry("L48", "" + JobLimits.PACKETS_PER_ATTEMPT),
                Map.entry("L51", JobLimits.MAX_TURNS + " / " + JobLimits.MAX_TOOL_CALLS),
                Map.entry("L52", number(JobLimits.MAX_TOOL_RESULT_BYTES / 1024.0) + " KiB"),
                Map.entry(
                        "L53",
                        String.format(Locale.ROOT, "%,d", JobLimits.MAX_OUTPUT_TOKENS_PER_CALL)
                                + " as default"),
                Map.entry("L54", mib(JobLimits.MAX_AI_REQUEST_BYTES)),
                Map.entry(
                        "L59",
                        JobLimits.MAX_AI_CALLS_READING + " / " + JobLimits.MAX_AI_CALLS_AGENT_RUN));
    }

    private static String minutes(Duration time) {
        return number(time.toMillis() / 60_000.0);
    }

    private static String seconds(Duration time) {
        return number(time.toMillis() / 1000.0);
    }

    private static String cpus(long nanoCpus) {
        return number(nanoCpus / 1e9) + " CPU";
    }

    private static String mib(long bytes) {
        return number(bytes / (1024.0 * 1024)) + " MiB";
    }

    private static String gib(long bytes) {
        return number(bytes / (1024.0 * 1024 * 1024)) + " GiB";
    }

    /** Without rounding, so a value beside the limit is seen. */
    private static String number(double value) {
        return value == Math.rint(value) ? "" + (long) value : "" + value;
    }
}
