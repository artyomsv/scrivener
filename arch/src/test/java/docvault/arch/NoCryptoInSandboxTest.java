package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.ModuleFile.Dependency;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-02: sandbox-* and gateway have no path to vault-crypto or Tink, also not over another
 * module. They must not be able to open anything.
 */
@Covers("NFR-23")
class NoCryptoInSandboxTest extends ArchitectureTest {

    private static final Pattern FILE =
            Pattern.compile("(gateway|sandbox-[^/]+)/(?:build\\.gradle\\.kts|gradle\\.lockfile)");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-02",
                NoCryptoInSandboxTest::check,
                List.of(
                        fault("gateway", "implementation(project(\":vault-crypto\"))"),
                        fault("sandbox-api", "testImplementation(project(\":vault-crypto\"))"),
                        fault("sandbox-k8s", "api(project(\":agent\"))"),
                        fault("sandbox-docker", "implementation(libs.tink)"),
                        fault("sandbox-probe", "implementation(\"com.google.crypto.tink:tink\")"),
                        new PlantedFault(
                                "sandbox-runner/gradle.lockfile",
                                "com.google.crypto.tink:tink:0.0.0=runtimeClasspath\n")),
                List.of());
    }

    private static PlantedFault fault(String module, String dependency) {
        return new PlantedFault(
                Modules.buildFile(module), "dependencies {\n  " + dependency + "\n}\n");
    }

    @Test
    void aPathOverOtherModulesIsFound() {
        Repository good =
                Repository.empty()
                        .with(
                                "gateway/build.gradle.kts",
                                "dependencies { implementation(project(\":job-contract\")) }")
                        .with("gateway/gradle.lockfile", "test:test:0.0.0=runtimeClasspath\n")
                        .with(
                                "vault-crypto/build.gradle.kts",
                                "dependencies { api(\"com.google.crypto.tink:tink\") }");
        Repository bad =
                good.with(
                        "job-contract/build.gradle.kts",
                        "dependencies { api(project(\":vault-crypto\")) }");

        assertEquals(List.of(), check(good));
        assertEquals(
                List.of(
                        new Finding(
                                "gateway/build.gradle.kts",
                                1,
                                "gateway -> job-contract -> vault-crypto")),
                check(bad));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.paths()) {
            Matcher file = FILE.matcher(path);
            if (!file.matches()) {
                continue;
            }
            if (path.endsWith(".lockfile")) {
                Pattern tink = Pattern.compile("^" + Pattern.quote(Modules.TINK));
                findings.addAll(repository.find(tink, List.of(path)));
            } else {
                String module = file.group(1);
                String route = route(repository, module, new HashSet<>());
                if (!route.isEmpty()) {
                    findings.add(new Finding(path, 1, route));
                }
            }
        }
        return findings;
    }

    /** The first way from the module to crypto, or an empty text. */
    private static String route(Repository repository, String module, Set<String> seen) {
        if (module.equals(Modules.VAULT_CRYPTO) || module.startsWith(Modules.TINK)) {
            return module;
        }
        if (seen.add(module)) {
            for (String next : nextOf(repository, module)) {
                String route = route(repository, next, seen);
                if (!route.isEmpty()) {
                    return module + " -> " + route;
                }
            }
        }
        return "";
    }

    /** What the module names, and what the table permits: a later pull request may use it. */
    private static Set<String> nextOf(Repository repository, String module) {
        Set<String> next = new TreeSet<>();
        if (Modules.TABLE.containsKey(module)) {
            next.addAll(Modules.TABLE.get(module).modules());
        }
        for (Dependency dependency : ModuleFile.dependencies(repository, module)) {
            next.add(dependency.module());
            next.add(dependency.library());
        }
        next.remove("");
        return next;
    }
}
