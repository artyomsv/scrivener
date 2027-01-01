package docvault.service.deletion;

/**
 * The delete list does not have the entry that was just written. Without it, a restore would bring
 * the account back, so the task stays. The log shows only the name of this class.
 */
final class MissingEntryException extends RuntimeException {

    private static final long serialVersionUID = 1;
}
