package docvault.service.storage;

import java.net.UnknownHostException;

// Copied from artyomsv/code-spire, commit 676e33affc514e5c303e7380003b6f3bcb5ab7af, and changed:
// spire-object-store/src/main/java/dev/codespire/objectstore/ForbiddenAddressException.java,
// licence Apache-2.0.
/** A name leads to an address that nobody may call. The HTTP client permits only this type. */
final class ForbiddenAddressException extends UnknownHostException {

    private static final long serialVersionUID = 1;

    ForbiddenAddressException() {
        super("the address is refused");
    }
}
