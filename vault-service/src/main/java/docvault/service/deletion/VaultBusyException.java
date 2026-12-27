package docvault.service.deletion;

/**
 * Another transaction has the vault, and the deletion is late already. The log line of the round
 * names this class (docs/runbooks/R05-deletion-late.md).
 */
final class VaultBusyException extends RuntimeException {

    private static final long serialVersionUID = 1;

    VaultBusyException() {
        super("a deletion is late, and its vault is busy");
    }
}
