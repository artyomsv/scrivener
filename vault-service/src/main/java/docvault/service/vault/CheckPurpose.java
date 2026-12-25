package docvault.service.vault;

/**
 * What a check is good for (README, section 9.4), with the table of docs/spec/01, section 14. The
 * method must be in the named state, at the start of the check and when the unlock key comes.
 */
public enum CheckPurpose {
    UNLOCK(VaultNeed.NONE, MethodState.ACTIVE),
    ENROL_METHOD(VaultNeed.OPEN_OR_NO_KEY_YET, MethodState.UNTESTED),
    TEST_METHOD(VaultNeed.OPEN, MethodState.ENROLLED),
    REPLACE_VAULT_CODE(VaultNeed.OPEN, MethodState.ACTIVE),
    REPLACE_RECOVERY_KEY(VaultNeed.OPEN, MethodState.ACTIVE),
    LOST_METHOD(VaultNeed.OPEN, MethodState.ACTIVE),
    EXPORT(VaultNeed.OPEN, MethodState.ACTIVE),
    GIVE_CONSENT(VaultNeed.OPEN, MethodState.ACTIVE),
    DELETE_ACCOUNT(VaultNeed.OPEN, MethodState.ACTIVE),
    /** Later. */
    INVITE_MEMBER(VaultNeed.OPEN, MethodState.ACTIVE);

    private enum VaultNeed {
        NONE,
        OPEN,
        OPEN_OR_NO_KEY_YET
    }

    private final VaultNeed vaultNeed;
    private final MethodState methodState;

    CheckPurpose(VaultNeed vaultNeed, MethodState methodState) {
        this.vaultNeed = vaultNeed;
        this.methodState = methodState;
    }

    boolean permits(VaultAccess vault) {
        return switch (vaultNeed) {
            case NONE -> true;
            case OPEN -> vault == VaultAccess.OPEN;
            case OPEN_OR_NO_KEY_YET -> vault != VaultAccess.LOCKED;
        };
    }

    MethodState methodState() {
        return methodState;
    }

    /** Else the service takes the active method of the kind. Of these there is only one. */
    boolean needsNamedMethod() {
        return this == ENROL_METHOD || this == TEST_METHOD;
    }
}
