package docvault.job.contract;

/** How an attempt ended (README, section 10.3): a normal end or a failure. */
public sealed interface EndCode permits NormalEnd, FailureCode {

    /** The name in messages and in the database. */
    String code();
}
