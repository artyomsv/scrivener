package docvault.job.contract;

import java.time.Duration;

/**
 * The default limits of the jobs (README, section 14: L30 to L49, L51 to L54 and L59). A comment
 * names the limit of the lines below it.
 */
public final class JobLimits {

    private static final int KIB = 1024;
    private static final int MIB = 1024 * KIB;
    private static final long GIB = 1024L * MIB;
    private static final long CPU = 1_000_000_000;

    // L30
    public static final int PAGES_PER_OCR_JOB = 40;
    // L31
    public static final Duration MAX_RUN = Duration.ofMinutes(30);
    // L32
    public static final Duration RUNNER_POLL = Duration.ofSeconds(3);
    // L33
    public static final Duration HEARTBEAT = Duration.ofSeconds(15);
    public static final Duration LEASE = Duration.ofSeconds(90);
    // L34
    public static final Duration TOKEN_LIFE = Duration.ofMinutes(5);
    // L35
    public static final int MAX_TRIES = 3;
    public static final Duration FIRST_PAUSE = Duration.ofSeconds(30);
    public static final Duration NEXT_PAUSE = Duration.ofMinutes(2);
    // L36
    public static final int UNITS_PER_RUNNER = 2;
    public static final int UNITS_PER_VAULT = 2;
    // L37
    public static final long MAX_RESULT_BYTES = 200_000_000;
    // L38
    public static final long DOCPROC_NANO_CPUS = 4 * CPU;
    public static final long DOCPROC_MEMORY_BYTES = 4 * GIB;
    public static final int DOCPROC_PROCESSES = 512;
    // L39
    public static final long AGENT_NANO_CPUS = CPU;
    public static final long AGENT_MEMORY_BYTES = GIB;
    public static final long GATEWAY_NANO_CPUS = CPU / 2;
    public static final long GATEWAY_MEMORY_BYTES = 192L * MIB;
    // L40
    public static final Duration MAX_SIGNATURE_AGE = Duration.ofDays(7);
    // L41
    public static final int MAX_PACKET_BYTES = 4 * MIB;
    // L42
    public static final Duration START_TIMEOUT = Duration.ofMinutes(3);
    // L43
    public static final int MAX_OUTPUTS = 41;
    // L44
    public static final int MAX_RESULT_BODY_BYTES = 16 * MIB;
    // L45
    public static final Duration AI_TIMEOUT = Duration.ofMinutes(5);
    public static final int MAX_AI_ANSWER_BYTES = 2 * MIB;
    // L46
    public static final Duration PAGE_TIMEOUT = Duration.ofSeconds(120);
    // L47
    public static final int MAX_PAGE_PIXELS = 100_000_000;
    // L48
    public static final int PACKETS_PER_ATTEMPT = 3;
    // L49
    public static final int PROBE_ROUNDS = 5;
    public static final Duration PROBE_DEADLINE = Duration.ofSeconds(60);
    // L51
    public static final int MAX_TURNS = 20;
    public static final int MAX_TOOL_CALLS = 40;
    // L52
    public static final int MAX_TOOL_RESULT_BYTES = 16 * KIB;
    // L53
    public static final int MAX_OUTPUT_TOKENS_PER_CALL = 4096;
    // L54
    public static final int MAX_AI_REQUEST_BYTES = 8 * MIB;
    // L59
    public static final int MAX_AI_CALLS_READING = 3;
    public static final int MAX_AI_CALLS_AGENT_RUN = 30;

    private JobLimits() {}
}
