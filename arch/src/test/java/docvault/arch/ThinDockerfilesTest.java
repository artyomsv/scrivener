package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-15: no Dockerfile runs Gradle or npm. ci/build.sh makes the outputs once, and the images
 * only copy them (part 11, section 9.1).
 */
@Covers("NFR-60")
class ThinDockerfilesTest extends ArchitectureTest {

    /** With all lines that belong to it, also those of a text after "<<". */
    private static final Pattern COMMAND =
            Pattern.compile(
                    "(?im)^[ \\t]*RUN\\b(?:[^\\n]*\\\\\\r?\\n)*"
                            + "(?:[^\\n]*<<-?[\"']?(\\w+)[\\s\\S]*?^\\t*\\1$|[^\\n]*)");

    private static final Pattern BUILD_TOOL =
            Pattern.compile("\\b(?:gradlew?|mvnw?|npm|npx|pnpm|yarn|node|javac)\\b");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-15",
                ThinDockerfilesTest::check,
                List.of(
                        dockerfile("RUN ./gradlew build"),
                        dockerfile("run --mount=type=cache,target=/a npm ci"),
                        dockerfile("RUN echo a \\\n  && gradle build"),
                        dockerfile("RUN <<EOF\nset -e\nnpm ci\nEOF")),
                List.of());
    }

    private static PlantedFault dockerfile(String command) {
        return new PlantedFault("deploy/images/TEST.Dockerfile", "FROM scratch\n" + command + "\n");
    }

    @Test
    void aNameInACopyIsNoCommand() {
        Repository repository =
                Repository.empty()
                        .with(
                                "deploy/images/TEST.Dockerfile",
                                """
                                # RUN npm ci
                                FROM scratch
                                COPY build/licences/npm~*.txt /licenses/
                                RUN apk --no-cache upgrade \\
                                  && true
                                COPY gradle /gradle
                                """);

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.pathsEndingWith("Dockerfile")) {
            String code = repository.code(path);
            Matcher command = COMMAND.matcher(code);
            while (command.find()) {
                Matcher tool = BUILD_TOOL.matcher(command.group());
                if (tool.find()) {
                    findings.add(Finding.at(path, code, command.start(), "runs " + tool.group()));
                }
            }
        }
        return findings;
    }
}
