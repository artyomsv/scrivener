package docvault.job.contract;

/** Where a job is (README, section 10.2). */
public enum JobState {
    WAITING_UNLOCK,
    QUEUED,
    STARTING,
    RUNNING,
    RESULT_STORED,
    DONE,
    FAILED,
    CANCELLED
}
