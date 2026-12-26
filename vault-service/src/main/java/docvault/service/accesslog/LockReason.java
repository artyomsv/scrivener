package docvault.service.accesslog;

/** Why a vault session ended. The fixed list of docs/spec/README, section 9.2. */
public enum LockReason {
    IDLE,
    TOTAL,
    USER_LOCK,

    /**
     * The unlock had a fault after its transaction, so nobody has the cookie of this session. Or
     * the vault did not open again for this session after a restart.
     */
    UNLOCK_FAILED,
    USER_LOCK_ALL,
    USER_ENDED_SESSION,
    LOGOUT,
    LOGIN_CHANGED,
    METHOD_REMOVED,
    ACCOUNT_CLOSING
}
