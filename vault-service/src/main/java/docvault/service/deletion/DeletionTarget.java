package docvault.service.deletion;

/** What a deletion takes away (docs/spec/README.md, section 9.9). */
public enum DeletionTarget {
    ACCOUNT,
    PERIOD,
    UPLOAD,
    DOCUMENT,
    AGENT_RUN,
    FROZEN_FILING,
    UNLOCK_METHOD
}
