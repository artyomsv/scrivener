package docvault.service.storage;

import java.util.Locale;

// Copied from artyomsv/code-spire, commit 676e33affc514e5c303e7380003b6f3bcb5ab7af, and changed:
// spire-object-store/src/main/java/dev/codespire/objectstore/StoreFault.java, licence Apache-2.0.
/**
 * Why a call to S3 failed. Only this name leaves the package. The text of the server and the called
 * address never do.
 */
public enum StoreFault {
    /** No answer, a cut connection, or a time limit. */
    UNREACHABLE,

    /** The certificate is not trusted, or the server speaks no TLS. */
    TLS,

    /** The key is wrong or has not this right. */
    ACCESS_DENIED,
    NO_SUCH_BUCKET,
    NO_SUCH_OBJECT,

    /** The bucket is in another region than the configured one. */
    REGION_MISMATCH,

    /** The name leads to this machine or to a link-local address. Nothing was sent. */
    ADDRESS_REFUSED,

    /** The file has more bytes than the caller permits. */
    TOO_LARGE,

    /** Not the fault of S3: the stream of the caller broke or had another length. */
    SOURCE_BROKEN,

    /** Not the fault of S3: the marker of the bucket is missing or is not ours. */
    WRONG_BUCKET,

    /** Any other answer. */
    OTHER;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
