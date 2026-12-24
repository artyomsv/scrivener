package docvault.job.contract;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * The failure codes that a sandbox may send (part 04, section 8.4). A sandbox is not trusted, so
 * another code counts as {@link FailureCode#INTERNAL_ERROR}.
 */
public final class SandboxCodes {

    private SandboxCodes() {}

    public static Set<FailureCode> permittedFor(JobType type) {
        EnumSet<FailureCode> codes =
                EnumSet.of(
                        FailureCode.PACKET_INVALID,
                        FailureCode.INTERNAL_ERROR,
                        FailureCode.JOB_TIMEOUT);
        codes.addAll(onlyFor(type));
        return Collections.unmodifiableSet(codes);
    }

    private static Set<FailureCode> onlyFor(JobType type) {
        return switch (type) {
            case SCAN ->
                    EnumSet.of(
                            FailureCode.VIRUS_FOUND,
                            FailureCode.SIGNATURES_TOO_OLD,
                            FailureCode.FILE_TYPE_REFUSED,
                            FailureCode.FILE_HAS_PASSWORD,
                            FailureCode.FILE_DAMAGED,
                            FailureCode.TOO_MANY_PAGES,
                            FailureCode.PAGE_TOO_LARGE);
            case OCR ->
                    EnumSet.of(
                            FailureCode.FILE_DAMAGED,
                            FailureCode.PAGE_TOO_LARGE,
                            FailureCode.OCR_FAILED);
            case STATEMENT_IMPORT ->
                    EnumSet.of(FailureCode.FILE_DAMAGED, FailureCode.STATEMENT_INVALID);
            case SPLIT, EXTRACT -> aiCodes();
            case QUESTION, YEAR_ANALYSIS -> {
                EnumSet<FailureCode> codes = aiCodes();
                codes.add(FailureCode.AGENT_STEP_LIMIT);
                yield codes;
            }
        };
    }

    private static EnumSet<FailureCode> aiCodes() {
        return EnumSet.of(
                FailureCode.AI_PROVIDER_UNAVAILABLE,
                FailureCode.AI_REQUEST_REFUSED,
                FailureCode.ANSWER_INVALID,
                FailureCode.ANSWER_TRUNCATED,
                FailureCode.JOB_BUDGET_REACHED);
    }
}
