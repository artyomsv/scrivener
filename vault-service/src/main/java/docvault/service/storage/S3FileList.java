package docvault.service.storage;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Object;

/** The list of a real bucket. It asks only for lists, so it needs no other right. */
record S3FileList(S3Client client, String bucket, S3Keys keys) implements FileList {

    @Override
    public Instant markedAt() {
        return S3ObjectStore.named(() ->
                one(BucketMarker.KEY)
                        .map(S3Object::lastModified)
                        .orElseThrow(() -> new ObjectStoreException(StoreFault.NO_SUCH_OBJECT)));
    }

    @Override
    public void visit(int size, Predicate<List<ListedFile>> page) {
        keys.visit(size, objects -> page.test(objects.stream().map(S3FileList::listed).toList()));
    }

    private static ListedFile listed(S3Object object) {
        return new ListedFile(S3ObjectStore.nameOf(object.key()), object.lastModified());
    }

    @Override
    public boolean isThere(ObjectName name) {
        return S3ObjectStore.named(() -> one(S3ObjectStore.key(name)).isPresent());
    }

    /** The keys have an order, and this one is the first of all that begin with it. */
    private Optional<S3Object> one(String key) {
        return client
                .listObjectsV2(request -> request.bucket(bucket).prefix(key).maxKeys(1))
                .contents()
                .stream()
                .filter(object -> object.key().equals(key))
                .findFirst();
    }
}
