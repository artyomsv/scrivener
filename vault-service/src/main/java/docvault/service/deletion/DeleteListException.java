package docvault.service.deletion;

import java.util.Optional;
import java.util.UUID;

/** Nothing of the delete list may be used. The message is only the code. */
final class DeleteListException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final DeleteListFault fault;

    /** The random name of the file, when one file is the reason. */
    private final UUID entry;

    DeleteListException(DeleteListFault fault) {
        this(fault, null);
    }

    DeleteListException(DeleteListFault fault, UUID entry) {
        super(fault.toString());
        this.fault = fault;
        this.entry = entry;
    }

    DeleteListFault fault() {
        return fault;
    }

    Optional<UUID> entry() {
        return Optional.ofNullable(entry);
    }
}
