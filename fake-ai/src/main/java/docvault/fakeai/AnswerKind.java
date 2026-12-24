package docvault.fakeai;

/** What the server does with one request. The script names it in the field "kind". */
public enum AnswerKind {
    /** A normal text answer. */
    TEXT,
    /** The model wants to call one tool. */
    TOOL_CALL,
    /** A text that stopped at the token limit. */
    CUT,
    /** Status 200 with this text as the whole body, for example half a JSON text. */
    BROKEN_BODY,
    /** A text answer without token numbers. */
    NO_USAGE,
    /** Status 401, also when the key was right. */
    UNAUTHORIZED,
    /** Status 429 with the header Retry-After. */
    RATE_LIMITED,
    /** Status 500. */
    SERVER_ERROR,
    /** Status 307 to another path of this server, so a client that follows it is seen here. */
    REDIRECT,
    /** A text answer that comes after a pause. */
    LATE,
    /** A text answer that holds the key of the request. */
    REPEATS_KEY
}
