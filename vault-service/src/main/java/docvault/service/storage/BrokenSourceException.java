package docvault.service.storage;

import java.io.IOException;

/** The stream of the caller broke, or it has another length than the caller said. */
final class BrokenSourceException extends IOException {

    private static final long serialVersionUID = 1;

    BrokenSourceException() {
        super("the source is broken");
    }
}
