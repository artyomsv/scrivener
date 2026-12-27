package docvault.service.deletion;

/**
 * The login is perhaps still there, so the task waits. It has no cause, because the text of the
 * cause can hold the ID of the user.
 */
final class LoginDeletionException extends RuntimeException {

    private static final long serialVersionUID = 1;

    private final LoginDeletionFault fault;

    LoginDeletionException(LoginDeletionFault fault) {
        super(fault.toString());
        this.fault = fault;
    }

    LoginDeletionFault fault() {
        return fault;
    }
}
