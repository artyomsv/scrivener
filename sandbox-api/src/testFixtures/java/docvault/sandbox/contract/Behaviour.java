package docvault.sandbox.contract;

/** What the sandbox of a unit does in the contract test. An arm chooses its images for it. */
public enum Behaviour {
    /** It ends at once with exit code 0. */
    ENDS_WELL,
    /** It ends at once with another exit code. */
    CRASHES,
    /** It works longer than any test waits. */
    RUNS_ON,
    /** The start fails after a part of the unit exists. */
    DOES_NOT_START
}
