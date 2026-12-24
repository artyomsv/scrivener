package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.ModuleFile.Dependency;
import docvault.arch.Modules.Permitted;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** T-ARC-01: a module depends only on what the table of README, section 3.1 permits. */
@Covers("NFR-06")
class ModuleDependenciesTest extends ArchitectureTest {

    private static final Pattern MODULE_FILE = Pattern.compile("([^/]+)/build\\.gradle\\.kts");

    private static final Pattern NAME_IN_README = Pattern.compile("`([a-z0-9-]+)`");

    /** The included build with the plugins. It is no module and depends on none. */
    private static final String BUILD_LOGIC = "build-logic";

    private static final String CATALOGUE =
            """
            [libraries]
            tink = { module = "com.google.crypto.tink:tink", version.ref = "a" }
            docker-java-core = "com.github.docker-java:docker-java-core:0"
            test = { module = "test:test" }
            """;

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-01",
                ModuleDependenciesTest::check,
                List.of(
                        fault("agent", "implementation(project(\":vault-service\"))"),
                        fault("sandbox-api", "testImplementation(project(\":sandbox-runner\"))"),
                        fault("text-index", "api(project(path = \":vault-crypto\"))"),
                        fault(
                                "text-index",
                                "testImplementation(testFixtures(project(\":agent\")))"),
                        fault(
                                "sandbox-docker",
                                "implementation(testFixtures(project(\":sandbox-api\")))"),
                        fault("vault-service", "implementation(project(\":pack-ch-zh-tax\"))"),
                        fault("vault-service", "testRuntimeOnly(project(\":pack-ch-zh-tax\"))"),
                        fault("vault-service", "implementation(projects.packApi)"),
                        fault("vault-service", "\"api\"(project(\":gateway\"))"),
                        fault("job-contract", "api(libs.tink)"),
                        fault("sandbox-probe", "runtimeOnly(\"test:test\")"),
                        fault("gateway", "implementation(libs.not.in.the.catalogue)"),
                        fault("TEST-module", "")),
                List.of());
    }

    private static PlantedFault fault(String module, String dependency) {
        return new PlantedFault(
                Modules.buildFile(module), "dependencies {\n  " + dependency + "\n}\n");
    }

    @Test
    void permittedDependenciesAreNoFault() {
        Repository repository =
                Repository.empty()
                        .with("gradle/libs.versions.toml", CATALOGUE)
                        .with("build-logic/build.gradle.kts", "dependencies { api(libs.test) }")
                        .with(
                                "vault-crypto/build.gradle.kts",
                                """
                                dependencies {
                                  api(libs.tink)
                                  testImplementation(platform(libs.test))
                                }
                                """)
                        .with(
                                "sandbox-docker/build.gradle.kts",
                                """
                                dependencies {
                                  api(project(":sandbox-api"))
                                  implementation(libs.docker.java.core)
                                  testImplementation(testFixtures(project(":sandbox-api")))
                                }
                                """)
                        .with(
                                "vault-service/build.gradle.kts",
                                """
                                dependencies {
                                  implementation(libs.test)
                                  implementation(project(":pack-api"))
                                  runtimeOnly(project(":pack-ch-zh-tax"))
                                }
                                """);

        assertEquals(List.of(), check(repository));
    }

    @Test
    void theTableIsTheOneOfTheReadme() {
        Map<String, Set<String>> table = new HashMap<>();
        Modules.TABLE.forEach((name, permitted) -> table.put(name, permitted.modules()));

        assertEquals(table, tableOfReadme(Repository.ofThisBuild().text("docs/spec/README.md")));
    }

    /** Module and permitted modules of each row with a Java module. */
    private static Map<String, Set<String>> tableOfReadme(String readme) {
        int start = readme.indexOf("### 3.1 ");
        Map<String, Set<String>> table = new HashMap<>();
        for (String row :
                readme.substring(start, readme.indexOf("\n### ", start)).split("\n", -1)) {
            String[] cells = row.split("\\|", -1);
            if (cells.length == 7 && cells[2].matches(" (?:Java|Quarkus) .*")) {
                Set<String> permitted = namesIn(cells[5]);
                permitted.retainAll(Modules.TABLE.keySet());
                table.put(namesIn(cells[1]).iterator().next(), permitted);
            }
        }
        return table;
    }

    private static Set<String> namesIn(String cell) {
        Set<String> names = new HashSet<>();
        Matcher name = NAME_IN_README.matcher(cell);
        while (name.find()) {
            names.add(name.group(1));
        }
        return names;
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.paths()) {
            Matcher file = MODULE_FILE.matcher(path);
            if (!file.matches() || file.group(1).equals(BUILD_LOGIC)) {
                continue;
            }
            String module = file.group(1);
            Permitted permitted = Modules.TABLE.get(module);
            if (permitted == null) {
                findings.add(new Finding(path, 1, module + " is not in README, section 3.1"));
                continue;
            }
            for (Dependency dependency : ModuleFile.dependencies(repository, module)) {
                if (!isPermitted(module, permitted, dependency)) {
                    findings.add(dependency.finding());
                }
            }
        }
        return findings;
    }

    private static boolean isPermitted(String module, Permitted permitted, Dependency dependency) {
        if (dependency.isUnreadable()) {
            return false;
        }
        // Test fixtures hold fakes. They never go into a product.
        if (dependency.isFixture() && !dependency.isForTests()) {
            return false;
        }
        String target = dependency.module();
        if (target.isEmpty()) {
            return dependency.isForTests()
                    || permitted.libraries().stream().anyMatch(dependency.library()::startsWith);
        }
        boolean pack =
                module.equals(Modules.VAULT_SERVICE)
                        && target.equals(Modules.PACK)
                        && dependency.configuration().equals("runtimeOnly");
        return pack || target.equals(module) || permitted.modules().contains(target);
    }
}
