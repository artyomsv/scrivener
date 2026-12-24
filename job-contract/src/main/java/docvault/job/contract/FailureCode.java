package docvault.job.contract;

import java.util.Locale;

/** Why a job failed (README, section 10.3). */
public enum FailureCode implements EndCode {
    VIRUS_FOUND(Reaction.STOP),
    SIGNATURES_TOO_OLD(Reaction.TRY_AGAIN),
    FILE_TYPE_REFUSED(Reaction.STOP),
    FILE_HAS_PASSWORD(Reaction.STOP),
    FILE_DAMAGED(Reaction.STOP),
    TOO_MANY_PAGES(Reaction.STOP),
    PAGE_TOO_LARGE(Reaction.STOP),
    VAULT_FULL(Reaction.STOP),
    OCR_FAILED(Reaction.TRY_AGAIN),
    STATEMENT_INVALID(Reaction.STOP),
    CONSENT_MISSING(Reaction.STOP),
    AI_LIMIT_REACHED(Reaction.STOP),
    JOB_BUDGET_REACHED(Reaction.STOP),
    AI_PROVIDER_UNAVAILABLE(Reaction.TRY_AGAIN),
    AI_REQUEST_REFUSED(Reaction.STOP),
    ANSWER_INVALID(Reaction.TRY_AGAIN),
    ANSWER_TRUNCATED(Reaction.STOP),
    AGENT_STEP_LIMIT(Reaction.STOP),
    SANDBOX_START_FAILED(Reaction.TRY_AGAIN),
    SANDBOX_LOST(Reaction.TRY_AGAIN),
    SANDBOX_MEMORY(Reaction.TRY_AGAIN),
    JOB_TIMEOUT(Reaction.TRY_AGAIN),
    ISOLATION_NOT_PROVEN(Reaction.STOP_WITH_ALARM),
    SECOND_KEY_REFUSED(Reaction.STOP_WITH_ALARM),
    PACKET_INVALID(Reaction.TRY_AGAIN),
    RESULT_INVALID(Reaction.STOP),
    INTERNAL_ERROR(Reaction.TRY_AGAIN);

    private enum Reaction {
        TRY_AGAIN,
        STOP,
        STOP_WITH_ALARM
    }

    private final Reaction reaction;

    FailureCode(Reaction reaction) {
        this.reaction = reaction;
    }

    @Override
    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The job starts again by itself, as long as it has tries left. */
    public boolean isTriedAgain() {
        return reaction == Reaction.TRY_AGAIN;
    }

    /** The operator gets an alarm. */
    public boolean raisesAlarm() {
        return reaction == Reaction.STOP_WITH_ALARM;
    }
}
