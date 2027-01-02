package docvault.service.storage;

import java.util.List;
import java.util.stream.Stream;
import software.amazon.awssdk.services.s3.model.DeleteMarkerEntry;
import software.amazon.awssdk.services.s3.model.ListObjectVersionsResponse;
import software.amazon.awssdk.services.s3.model.ObjectVersion;

/** What a bucket really holds, with each old version and each delete mark. */
public final class StoredVersions {

    private StoredVersions() {}

    /**
     * One line for each version, with a digest of its bytes.
     *
     * @param prefix the start of the keys. An empty text gives the whole bucket
     */
    public static List<String> in(TestObjectStore server, String bucket, String prefix) {
        ListObjectVersionsResponse all = all(server, bucket, prefix);
        return Stream.concat(
                        all.versions().stream()
                                .map(version ->
                                        String.join(
                                                " ",
                                                version.key(),
                                                version.versionId(),
                                                version.eTag(),
                                                version.size().toString())),
                        all.deleteMarkers().stream()
                                .map(mark -> mark.key() + " " + mark.versionId() + " deleted"))
                .toList();
    }

    /** Each key of the bucket, also one that has only old versions. */
    public static List<String> keys(TestObjectStore server, String bucket) {
        ListObjectVersionsResponse all = all(server, bucket, "");
        return Stream.concat(
                        all.versions().stream().map(ObjectVersion::key),
                        all.deleteMarkers().stream().map(DeleteMarkerEntry::key))
                .distinct()
                .toList();
    }

    private static ListObjectVersionsResponse all(
            TestObjectStore server, String bucket, String prefix) {
        ListObjectVersionsResponse all =
                server.admin().listObjectVersions(request -> request.bucket(bucket).prefix(prefix));
        if (Boolean.TRUE.equals(all.isTruncated())) {
            throw new IllegalStateException("the bucket has more versions than one answer");
        }
        return all;
    }
}
