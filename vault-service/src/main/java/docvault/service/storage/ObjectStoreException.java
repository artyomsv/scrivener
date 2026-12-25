package docvault.service.storage;

// Copied from artyomsv/code-spire, commit 676e33affc514e5c303e7380003b6f3bcb5ab7af, and changed:
// spire-object-store/src/main/java/dev/codespire/objectstore/ObjectStoreException.java, licence
// Apache-2.0.
/**
 * A call to S3 failed. It has no cause, because the text of the cause can hold the answer of the
 * server or the called address.
 */
public final class ObjectStoreException extends RuntimeException {

    private static final long serialVersionUID = 1;

    private final StoreFault fault;

    ObjectStoreException(StoreFault fault) {
        super(fault.toString());
        this.fault = fault;
    }

    public StoreFault fault() {
        return fault;
    }
}
