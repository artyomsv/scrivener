package docvault.sandbox.fake;

/** A fault of the arm itself, against the contract. Only the test of the contract plans it. */
enum BrokenPromise {
    LEAVES_UNIT_BEHIND,
    LEAVES_HIDDEN_NETWORK,
    SECOND_DESTROY_FAILS,
    DESTROYS_ALL_UNITS,
    FORGETS_AT_RESTART,
    KEEPS_REST_OF_FAILED_START,
    KEEPS_SECRETS,
    HIDES_CRASH,
    IGNORES_STOP,
    IGNORES_DEADLINE,
    MISSES_LOSS,
    REPORTS_GONE_UNIT
}
