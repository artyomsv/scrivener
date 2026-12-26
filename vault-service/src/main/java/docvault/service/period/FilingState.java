package docvault.service.period;

/** The state of a return (docs/spec/README, section 9.8). It is calculated and never stored. */
public enum FilingState {
    DRAFT,
    READY,
    FROZEN
}
