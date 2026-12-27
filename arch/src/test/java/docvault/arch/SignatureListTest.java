package docvault.arch;

import java.util.List;
import java.util.regex.Pattern;

/**
 * T-ARC-46: the list of the signature files is only the one in the image docproc. The tests lay
 * another list over it. If the product could do this, a file could switch a signature off.
 */
class SignatureListTest extends ArchitectureTest {

    /** The list, its folder in the image, and the variable with which Python finds other code. */
    private static final Pattern WAY_TO_ANOTHER_LIST =
            Pattern.compile("signature_set|PYTHONPATH|(?<![\\w/.])/app(?![\\w.-])");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-46",
                SignatureListTest::check,
                List.of(
                        new PlantedFault(
                                "deploy/local/compose.yml",
                                "      - ./TEST.py:/app/docproc/signature_set.py:ro\n"),
                        new PlantedFault("deploy/local/compose.yml", "      - ./TEST:/app:ro\n"),
                        new PlantedFault(
                                "deploy/helm/docvault/templates/TEST.yaml",
                                "      mountPath: /app/docproc\n"),
                        new PlantedFault(
                                "TEST-module/src/main/java/Test.java",
                                "String target = \"/app\";\n"),
                        new PlantedFault(
                                "TEST-module/src/main/java/Test.java",
                                "String name = \"PYTHONPATH\";\n"),
                        new PlantedFault(
                                "TEST-module/src/main/resources/application.properties",
                                "test.mount=/app/docproc\n")),
                List.of());
    }

    private static List<Finding> check(Repository repository) {
        List<String> product =
                repository
                        .pathsEndingWith(
                                ".java",
                                ".properties",
                                ".json",
                                ".yml",
                                ".yaml",
                                ".tpl",
                                ".hcl",
                                ".sh",
                                ".example")
                        .stream()
                        .filter(path -> path.startsWith("deploy/") || path.contains("/src/main/"))
                        .toList();
        return repository.find(WAY_TO_ANOTHER_LIST, product);
    }
}
