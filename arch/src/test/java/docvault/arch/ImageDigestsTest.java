package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** T-ARC-17: a foreign image has a digest, because the same tag can be another image tomorrow. */
class ImageDigestsTest extends ArchitectureTest {

    private static final String LIST = "deploy/images.lock";

    private static final String DIGEST = "@sha256:[0-9a-f]{64}";

    private static final Pattern LIST_LINE =
            Pattern.compile("[a-z0-9-]+ \\d+(?:\\.\\d+)*[\\w.-]* [a-z0-9./:_-]+" + DIGEST);

    private static final Pattern HAS_DIGEST = Pattern.compile("[^@\\s]+" + DIGEST);

    /** Group 1 or 3 is an image, group 2 is the name that the file gives to this stage. */
    private static final Pattern IMAGE_IN_DOCKERFILE =
            Pattern.compile(
                    "(?im)^\\s*FROM\\s+(?:--\\S+\\s+)*(\\S+)(?:\\s+AS\\s+(\\S+))?"
                            + "|^\\s*COPY\\s.*--from=(\\S+)");

    private static final Pattern IMAGE_IN_YAML =
            Pattern.compile("(?m)^[ \\t-]*image:[ \\t]*[\"']?([^\\s\"']+)");

    /** Own base images (part 11, section 9.2). Without "/" and ":" the build itself gives them. */
    private static final Set<String> OWN_BASES =
            Set.of("base-jre", "base-web", "base-ops", "base-jlink", "docproc-base");

    private static final String GOOD = "test.example/test:1@sha256:" + "0".repeat(64);

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-17",
                ImageDigestsTest::check,
                List.of(
                        new PlantedFault(LIST, "test 1.0 test.example/test:1.0\n"),
                        new PlantedFault(LIST, "test 1.0 test.example/test@sha256:00\n"),
                        new PlantedFault(LIST, "test latest " + GOOD + "\n"),
                        dockerfile("FROM test.example/test:1.0"),
                        dockerfile("FROM --platform=linux/amd64 test AS other"),
                        dockerfile("FROM " + GOOD + "\nCOPY --from=test:1.0 /a /b"),
                        new PlantedFault(
                                "deploy/local/TEST-compose.yml",
                                "services:\n  test:\n    image: test.example/test:1.0\n")),
                List.of());
    }

    private static PlantedFault dockerfile(String text) {
        return new PlantedFault("deploy/images/TEST/Dockerfile", text + "\n");
    }

    @Test
    void goodFilesHaveNoFault() {
        Repository repository =
                Repository.empty()
                        .with(LIST, "# a comment\n\ntest 1.0-alpine " + GOOD + "\n")
                        .with(
                                "deploy/images/TEST/Dockerfile",
                                """
                                ARG BASE
                                FROM ${BASE} AS build
                                FROM build AS second
                                FROM base-jre
                                COPY --chown=1 --from=second /a /b
                                COPY --from=0 /a /b
                                FROM scratch
                                """)
                        .with(
                                "deploy/local/TEST-compose.yml",
                                """
                                a:
                                  image: vault-service:local
                                b:
                                  image: "${TEST_IMAGE:?}"
                                c:
                                  image:
                                    name: test
                                d:
                                  image: {{ .Values.test }}
                                e:
                                  image: %s
                                """
                                        .formatted(GOOD));

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        if (repository.has(LIST)) {
            String[] lines = repository.code(LIST).split("\n", -1);
            for (int index = 0; index < lines.length; index++) {
                String line = lines[index].strip();
                if (!line.isEmpty() && !LIST_LINE.matcher(line).matches()) {
                    findings.add(new Finding(LIST, index + 1, line));
                }
            }
        }
        for (String path : repository.pathsEndingWith("Dockerfile")) {
            findings.addAll(checkDockerfile(path, repository.code(path)));
        }
        for (String path : repository.pathsEndingWith(".yml", ".yaml")) {
            String code = repository.code(path);
            Matcher image = IMAGE_IN_YAML.matcher(code);
            while (image.find()) {
                String name = image.group(1);
                if (!isFixed(name) && !name.matches("[a-z0-9-]+:local")) {
                    findings.add(Finding.at(path, code, image.start(1), "no digest: " + name));
                }
            }
        }
        return findings;
    }

    private static List<Finding> checkDockerfile(String path, String code) {
        List<Finding> findings = new ArrayList<>();
        Set<String> known = new HashSet<>(OWN_BASES);
        known.add("scratch");
        Matcher line = IMAGE_IN_DOCKERFILE.matcher(code);
        while (line.find()) {
            String name = line.group(1) == null ? line.group(3) : line.group(1);
            if (!isFixed(name) && !known.contains(name) && !name.matches("\\d+")) {
                findings.add(Finding.at(path, code, line.end() - 1, "no digest: " + name));
            }
            if (line.group(2) != null) {
                known.add(line.group(2));
            }
        }
        return findings;
    }

    /** A variable gets its value from the build, which takes it from the list. */
    private static boolean isFixed(String name) {
        return name.startsWith("$") || name.startsWith("{{") || HAS_DIGEST.matcher(name).matches();
    }
}
