package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** T-ARC-17: npm and Python packages have a fixed version and a hash. */
@Covers({"NFR-43", "NFR-63"})
class LockedPackagesTest extends ArchitectureTest {

    private static final Pattern NPM_GROUP =
            Pattern.compile("\"(?:\\w*[dD]ependencies|overrides)\"\\s*:\\s*\\{");

    private static final Pattern NPM_ENTRY = Pattern.compile("\"([^\"]+)\"\\s*:\\s*\"([^\"]*)\"");

    /** "$name" in "overrides" is the version that the same file already names. */
    private static final Pattern NPM_FIXED =
            Pattern.compile("(?:npm:.+@)?\\d+\\.\\d+\\.\\d+(?:-[\\w.-]+)?|\\$.+");

    private static final Pattern NPM_LOCKED_VERSION =
            Pattern.compile("\"version\": \"\\d+\\.\\d+\\.\\d+(?:[-+][\\w.+-]+)?\",?");

    private static final Pattern PYTHON_FIXED =
            Pattern.compile(
                    "[\\w.-]+(?:\\[[\\w.,-]+])?==\\d[\\w.!+]*\\s.*--hash=sha256:[0-9a-f]{64}.*");

    private static final String HASH = " --hash=sha256:" + "0".repeat(64);

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-17",
                LockedPackagesTest::check,
                List.of(
                        npm("{ \"dependencies\": { \"test\": \"^1.0.0\" } }"),
                        npm("{ \"devDependencies\": { \"test\": \"latest\" } }"),
                        npm("{ \"dependencies\": { \"test\": \"npm:other@1.x\" } }"),
                        npm(
                                "{ \"overrides\": { \"a\": { \"b\": \"1.0.0\" }, \"c\": \"~1.0.0\" } }"),
                        new PlantedFault(
                                "TEST-other/package.json",
                                "{ \"dependencies\": { \"test\": \"1.0.0\" } }"),
                        npmLock("\"version\": \"1.x\","),
                        npmLock("\"resolved\": \"git+ssh://test\",\n\"integrity\": \"sha512-0\","),
                        npmLock("\"resolved\": \"https://registry.npmjs.org/test.tgz\","),
                        python("test>=1.0" + HASH),
                        python("test" + HASH),
                        python("test==1.0"),
                        python("test==1.0 --hash=sha256:0"),
                        python("test @ git+https://test" + HASH),
                        new PlantedFault("tools/TEST/requirements.txt", "test==1.0")),
                List.of());
    }

    private static PlantedFault npm(String text) {
        return new PlantedFault("ui/package.json", text);
    }

    private static PlantedFault npmLock(String text) {
        return new PlantedFault("ui/package-lock.json", text);
    }

    private static PlantedFault python(String text) {
        return new PlantedFault("docproc/requirements.lock", text);
    }

    /** With a lock file beside it, only the version itself can be the fault. */
    @ParameterizedTest
    @ValueSource(strings = {"^1.0.0", "~1.0.0", "1.x", "1.0", "*", "latest", "npm:other@1.x", ""})
    void aVersionThatIsNotFixedIsFound(String version) {
        Repository repository =
                Repository.empty()
                        .with("ui/package-lock.json", "{}")
                        .with(
                                "ui/package.json",
                                "{ \"dependencies\": {\n\"test\": \"" + version + "\"\n} }");

        Finding expected = new Finding("ui/package.json", 2, "\"test\": \"" + version + "\"");
        assertEquals(List.of(expected), check(repository));
    }

    @Test
    void aVersionInOverridesIsFound() {
        String text = "{ \"overrides\": {\n\"a\": { \"b\": \"1.0.0\" },\n\"c\": \"~1.0.0\"\n} }";
        Repository repository =
                Repository.empty().with("ui/package-lock.json", "{}").with("ui/package.json", text);

        Finding expected = new Finding("ui/package.json", 3, "\"c\": \"~1.0.0\"");
        assertEquals(List.of(expected), check(repository));
    }

    @Test
    void goodFilesHaveNoFault() {
        Repository repository =
                Repository.empty()
                        .with(
                                "ui/package.json",
                                """
                                {
                                  "engines": { "node": "26.x" },
                                  "dependencies": { "a": "1.0.0", "b": "npm:@c/d@1.0.0-rc.1" },
                                  "overrides": { "e": { "a": "$a" } }
                                }
                                """)
                        .with(
                                "ui/package-lock.json",
                                """
                                "version": "1.0.0-rc.1",
                                "resolved": "https://registry.npmjs.org/test.tgz",
                                "integrity": "sha512-0",
                                "engines": { "node": ">=6" }
                                """)
                        .with(
                                "docproc/requirements.lock",
                                "# a comment\ntest[extra]==1.0.post1 \\\n   " + HASH + "\n");

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.pathsEndingWith("package.json")) {
            findings.addAll(checkNpm(repository, path));
        }
        for (String path : repository.pathsEndingWith("package-lock.json")) {
            findings.addAll(checkNpmLock(path, repository.text(path)));
        }
        for (String name : List.of("requirements.lock", "requirements.txt")) {
            for (String path : repository.pathsEndingWith(name)) {
                findings.addAll(checkPython(path, repository.code(path)));
            }
        }
        return findings;
    }

    private static List<Finding> checkNpm(Repository repository, String path) {
        String text = repository.text(path);
        List<Finding> findings = new ArrayList<>();
        Matcher group = NPM_GROUP.matcher(text);
        while (group.find()) {
            Matcher entry = NPM_ENTRY.matcher(text).region(group.end(), endOf(text, group.end()));
            while (entry.find()) {
                if (!NPM_FIXED.matcher(entry.group(2)).matches()) {
                    findings.add(Finding.at(path, text, entry.start(), entry.group()));
                }
            }
        }
        String lock = path.replace("package.json", "package-lock.json");
        if (NPM_GROUP.matcher(text).find() && !repository.has(lock)) {
            findings.add(new Finding(path, 1, "packages without " + lock));
        }
        return findings;
    }

    /** The end of the group that is open at this place. */
    private static int endOf(String text, int start) {
        int open = 1;
        int at = start;
        while (at < text.length() && open > 0) {
            char sign = text.charAt(at);
            open += sign == '{' ? 1 : 0;
            open -= sign == '}' ? 1 : 0;
            at++;
        }
        return at;
    }

    /** npm writes one value per line, and the hash directly after the address. */
    private static List<Finding> checkNpmLock(String path, String text) {
        List<Finding> findings = new ArrayList<>();
        String[] lines = text.split("\n", -1);
        for (int index = 0; index < lines.length; index++) {
            String line = lines[index].strip();
            String next = index + 1 < lines.length ? lines[index + 1].strip() : "";
            boolean good = true;
            if (line.startsWith("\"version\":")) {
                good = NPM_LOCKED_VERSION.matcher(line).matches();
            } else if (line.startsWith("\"resolved\":")) {
                good =
                        line.startsWith("\"resolved\": \"https://registry.npmjs.org/")
                                && next.startsWith("\"integrity\": \"sha512-");
            }
            if (!good) {
                findings.add(new Finding(path, index + 1, line));
            }
        }
        return findings;
    }

    /** One package can go over some lines, with "\" at the end of each line but the last. */
    private static List<Finding> checkPython(String path, String code) {
        List<Finding> findings = new ArrayList<>();
        String joined = code.replace("\\\n", "  ");
        for (String line : joined.split("\n", -1)) {
            String entry = line.strip();
            boolean option = entry.startsWith("--");
            if (!entry.isEmpty() && !option && !PYTHON_FIXED.matcher(entry).matches()) {
                findings.add(Finding.at(path, code, joined.indexOf(line), entry));
            }
        }
        return findings;
    }
}
