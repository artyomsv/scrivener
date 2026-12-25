package docvault.crypto;

/**
 * All labels of the fixed encoding (part 01, section 4). A label has one use and one list of
 * fields. A new label stands in a table of the specification first.
 */
enum Label {
    UNLOCK_KEY("docvault/v1/unlock-key"),
    METHOD_KEY_PAIR("docvault/v1/method-key-pair"),
    METHOD_LIST("docvault/v1/method-list"),
    SESSION_LOOKUP("docvault/v1/session-lookup"),
    SESSION_LOCK("docvault/v1/session-lock"),
    RESULT_KEY("docvault/v1/result-key"),

    SEAL_METHOD("docvault/v1/seal/method"),
    SEAL_JOB_PACKET("docvault/v1/seal/job-packet"),

    LOCK_CONTENT("docvault/v1/lock/content"),
    LOCK_DATA_KEY("docvault/v1/lock/data-key"),
    LOCK_OLD_VAULT_KEY("docvault/v1/lock/old-vault-key"),
    LOCK_RESULT_SECRET("docvault/v1/lock/result-secret"),
    LOCK_SESSION("docvault/v1/lock/session"),
    LOCK_RESULT("docvault/v1/lock/result"),

    SIGN_CORPUS_VERSION("docvault/v1/sign/corpus-version"),
    SIGN_CORPUS_RELEASE("docvault/v1/sign/corpus-release");

    private final String text;

    Label(String text) {
        this.text = text;
    }

    String text() {
        return text;
    }
}
