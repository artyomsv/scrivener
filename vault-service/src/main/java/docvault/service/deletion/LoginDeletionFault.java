package docvault.service.deletion;

import java.util.Locale;

/**
 * Why a login is not deleted yet (docs/spec/09, section 11.1). Only this name goes into the log.
 * The answer of Keycloak and the called address never do.
 */
enum LoginDeletionFault {
    /** No answer, a cut connection, a time limit, or a server that is not ready. */
    UNREACHABLE,

    /** The certificate is not trusted, or the server speaks no TLS. */
    TLS,

    /** The file is gone since the start, or holds no good secret now. Nothing was sent. */
    SECRET_NOT_VALID,

    /** This realm does not take the secret of our client. */
    CLIENT_REFUSED,

    /** Our client may not delete this user, or something blocks the deletion on the way. */
    RIGHT_MISSING,

    /** The paths for the administration do not take the new token of our client. */
    TOKEN_REFUSED,

    /** The ID of the user is none of Keycloak. Nothing was sent. */
    USER_ID_REFUSED,

    /** Any other answer. */
    OTHER;

    private static final int NO_LOGIN = 401;
    private static final int SERVER_FAULT = 500;

    /** For a status that has no meaning of its own for the question. */
    static LoginDeletionFault of(int status) {
        if (status == NO_LOGIN) {
            return TOKEN_REFUSED;
        }
        return status >= SERVER_FAULT ? UNREACHABLE : OTHER;
    }

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
