package docvault.service.storage;

import java.util.List;
import java.util.stream.Stream;
import software.amazon.awssdk.services.s3.model.ListObjectVersionsResponse;

/** What a bucket really holds, with each old version and each delete mark. */
public final class StoredVersions {

    private StoredVersions() {}

    /**
     * One line for each version, with a digest of its bytes.
     *
     * @param prefix the start of the keys
     */
    public static List<String> in(TestObjectStore server, String bucket, String prefix) {
        ListObjectVersionsResponse all =
                server.admin().listObjectVersions(request -> request.bucket(bucket).prefix(prefix));
        if (Boolean.TRUE.equals(all.isTruncated())) {
            throw new IllegalStateException("the bucket has more versions than one answer");
        }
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
}
