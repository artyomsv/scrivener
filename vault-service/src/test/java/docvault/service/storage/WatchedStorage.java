package docvault.service.storage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.GeneralSecurityException;
import java.util.function.UnaryOperator;
import software.amazon.awssdk.services.s3.S3Client;

/** The storage of the product with the rights of the app. A test sees each request to S3. */
public final class WatchedStorage {

    private WatchedStorage() {}

    public static S3ObjectStore files(
            TestObjectStore server, String bucket, UnaryOperator<S3Client> watch) {
        return TestObjectStore.opened(
                new S3ObjectStore(watch.apply(client(server, bucket)), bucket));
    }

    public static S3DeleteList list(TestObjectStore server, UnaryOperator<S3Client> watch) {
        String bucket = TestObjectStore.CONTROL;
        return TestObjectStore.opened(
                new S3DeleteList(watch.apply(client(server, bucket)), bucket));
    }

    private static S3Client client(TestObjectStore server, String bucket) {
        try {
            return S3Clients.client(server.settings(bucket, server.appKey()), server.lookup());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
