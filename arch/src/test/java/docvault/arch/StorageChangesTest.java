package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-43: only the classes below change something in S3. S3Keys asks the guard of the bucket
 * before each change (part 02, section 12.4). A call from another place could delete the row of a
 * file that stays in the right bucket.
 */
@Covers("NFR-55")
class StorageChangesTest extends ArchitectureTest {

    private static final String STORAGE = "vault-service/src/main/java/docvault/service/storage/";

    /** The calls of the client that write or delete, also as a reference to the method. */
    private static final Pattern CHANGE =
            Pattern.compile(
                    "(?:\\.|::)\\s*(?:"
                            + "(?:put|copy|delete|rename|restore|update)Object\\w*"
                            + "|(?:put|create|delete|update)(?:Bucket|PublicAccessBlock)\\w*"
                            + "|(?:create|complete|abort)MultipartUpload\\w*"
                            + "|uploadPart\\w*)\\b"
                            // Clients with other names for the same calls
                            + "|\\bS3(?:(?:Crt)?AsyncClient|TransferManager|Presigner)\\b");

    private static final String ASKS_THE_GUARD = "It asks the guard of the bucket before the call";

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-43",
                StorageChangesTest::check,
                List.of(
                        fault("client.putObject(a, b);"),
                        fault("client.deleteObject(a -> a.key(b));"),
                        fault("client.deleteObjects(a);"),
                        fault("client\n.deleteObject(a);"),
                        fault("client.copyObject(a);"),
                        fault("client.createMultipartUpload(a);"),
                        fault("client.uploadPart(a, b);"),
                        fault("client.putBucketVersioning(a);"),
                        fault("client.deleteBucket(a);"),
                        fault("b.forEach(client::deleteObject);"),
                        fault("S3AsyncClient a;"),
                        fault("S3TransferManager a;"),
                        // A named class may do only what stands in its line
                        new PlantedFault(
                                STORAGE + "S3MarkedBucket.java",
                                "class A { void a() { client.deleteObject(a); } }\n"),
                        new PlantedFault(
                                STORAGE + "S3ObjectStore.java",
                                "class A { void a() { client.putObject(a, b); } }\n"),
                        new PlantedFault(
                                STORAGE + "S3DeleteList.java",
                                "class A { void a() { client.deleteObject(a); } }\n")),
                List.of(
                        new Allowed(STORAGE + "S3Keys.java", ".putObject", ASKS_THE_GUARD),
                        new Allowed(STORAGE + "S3Keys.java", ".deleteObject", ASKS_THE_GUARD),
                        new Allowed(
                                STORAGE + "S3MarkedBucket.java",
                                ".putObject",
                                "It writes the marker, and the guard is closed until then")));
    }

    private static PlantedFault fault(String code) {
        return new PlantedFault(
                "TEST-module/src/main/java/docvault/test/A.java",
                "class A { void a() { " + code + " } }\n");
    }

    @Test
    void readingAndCommentsAreNoFault() {
        String code =
                """
                /** Not {@link S3AsyncClient}. */
                class A {
                    String a = "client.putObject(a)";
                    void a() { client.getObject(b); client.listObjectVersions(b); }
                }
                """;
        Repository repository =
                Repository.empty()
                        .with(STORAGE + "A.java", code)
                        .with(
                                "vault-service/src/test/java/docvault/TestA.java",
                                "class A { void a() { admin.putObject(b, c); } }\n");

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        return repository.pathsEndingWith(".java").stream()
                .filter(path -> path.contains("/src/main/java/"))
                .flatMap(path -> changes(path, repository.text(path)))
                .toList();
    }

    private static Stream<Finding> changes(String path, String text) {
        String code = Comments.removeWithTexts(text);
        return CHANGE.matcher(code)
                .results()
                .map(found ->
                        Finding.at(path, code, found.start(), found.group().replaceAll("\\s", "")));
    }
}
