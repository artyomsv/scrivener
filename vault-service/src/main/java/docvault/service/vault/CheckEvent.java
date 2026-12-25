package docvault.service.vault;

/** What can happen to a check. Only time is missing here: see {@link UnlockCheck#at}. */
enum CheckEvent {
    /** The unlock key passed steps 5 to 8 of docs/spec/01, section 8.3. */
    KEY_RIGHT,
    /** The unlock key, or its method, failed one of these steps. */
    KEY_WRONG,
    /** The action, or the unlock itself, uses the check. */
    USE,
    /** The user started another check with the same purpose. */
    NEWER_CHECK
}
