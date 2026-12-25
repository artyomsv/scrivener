package docvault.service.storage;

import java.io.IOException;
import java.util.Map;
import javax.net.ssl.SSLException;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.exception.ApiCallAttemptTimeoutException;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;

// Copied from artyomsv/code-spire, commit 676e33affc514e5c303e7380003b6f3bcb5ab7af, and changed:
// spire-object-store/src/main/java/dev/codespire/objectstore/StoreFaults.java, licence Apache-2.0.
/** Gives each failure of the client library its one name. */
final class StoreFaults {

    /** The error codes of S3 that have an own name. */
    private static final Map<String, StoreFault> BY_CODE =
            Map.of(
                    "AccessDenied", StoreFault.ACCESS_DENIED,
                    "InvalidAccessKeyId", StoreFault.ACCESS_DENIED,
                    "SignatureDoesNotMatch", StoreFault.ACCESS_DENIED,
                    "NoSuchBucket", StoreFault.NO_SUCH_BUCKET,
                    "NoSuchKey", StoreFault.NO_SUCH_OBJECT,
                    "PermanentRedirect", StoreFault.REGION_MISMATCH,
                    "AuthorizationHeaderMalformed", StoreFault.REGION_MISMATCH);

    private StoreFaults() {}

    static ObjectStoreException named(Exception failure) {
        return failure instanceof ObjectStoreException named
                ? named
                : new ObjectStoreException(of(failure));
    }

    private static StoreFault of(Exception failure) {
        if (failure instanceof AwsServiceException answered) {
            return BY_CODE.getOrDefault(codeOf(answered), StoreFault.OTHER);
        }
        if (failure instanceof ApiCallTimeoutException
                || failure instanceof ApiCallAttemptTimeoutException) {
            return StoreFault.UNREACHABLE;
        }
        // The first three are an IOException too, so they come before it.
        if (hasCause(failure, BrokenSourceException.class)) {
            return StoreFault.SOURCE_BROKEN;
        }
        if (hasCause(failure, ForbiddenAddressException.class)) {
            return StoreFault.ADDRESS_REFUSED;
        }
        if (hasCause(failure, SSLException.class)) {
            return StoreFault.TLS;
        }
        return hasCause(failure, IOException.class) ? StoreFault.UNREACHABLE : StoreFault.OTHER;
    }

    private static String codeOf(AwsServiceException answered) {
        AwsErrorDetails details = answered.awsErrorDetails();
        return details == null || details.errorCode() == null ? "" : details.errorCode();
    }

    private static boolean hasCause(Throwable failure, Class<? extends Throwable> type) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return true;
            }
        }
        return false;
    }
}
