package docvault.arch;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * T-ARC-17: a version of the catalogue is really used. The enforced BOM of Quarkus and an old
 * forced version win over the catalogue without a word, and then an update changes nothing.
 */
@Covers("NFR-43")
class CatalogueInUseTest extends ArchitectureTest {

    private static final String CATALOGUE = "gradle/libs.versions.toml";

    private static final Pattern VERSION =
            Pattern.compile("(?m)^([\\w-]+)\\s*=\\s*\"([^\"]+)\"\\s*$");

    private static final Pattern LIBRARY =
            Pattern.compile(
                    "module\\s*=\\s*\"([^\"]+)\",\\s*version(\\.ref)?\\s*=\\s*\"([^\"]+)\"");

    @Override
    Rule rule() {
        String own = "test = { module = \"com.google.crypto.tink:tink\", version = \"0.0.1\" }\n";
        String shared = own.replace("version = \"0.0.1\"", "version.ref = \"test\"");
        return new Rule(
                "T-ARC-17",
                CatalogueInUseTest::check,
                List.of(
                        new PlantedFault(CATALOGUE, "[libraries]\n" + own),
                        new PlantedFault(
                                CATALOGUE,
                                "[versions]\ntest = \"0.0.1\"\n\n[libraries]\n" + shared)),
                List.of());
    }

    private static List<Finding> check(Repository repository) {
        String code = repository.code(CATALOGUE);
        Map<String, String> versions = new HashMap<>();
        Matcher version = VERSION.matcher(code);
        while (version.find()) {
            versions.put(version.group(1), version.group(2));
        }
        Set<String> locked = locked(repository);
        List<Finding> findings = new ArrayList<>();
        Matcher library = LIBRARY.matcher(code);
        while (library.find()) {
            String module = library.group(1);
            String number = library.group(3);
            if (library.group(2) != null) {
                number = versions.getOrDefault(number, "without a version");
            }
            boolean used = locked.stream().anyMatch(name -> name.startsWith(module + ":"));
            if (used && !locked.contains(module + ":" + number)) {
                String text = module + " " + number + " is in no lock file, only another version";
                findings.add(Finding.at(CATALOGUE, code, library.start(), text));
            }
        }
        return findings;
    }

    /** Each "group:name:version" of all lock files of Gradle. */
    private static Set<String> locked(Repository repository) {
        Set<String> locked = new HashSet<>();
        for (String path : repository.pathsEndingWith("gradle.lockfile")) {
            for (String line : repository.text(path).split("\n", -1)) {
                locked.add(line.split("=", 2)[0]);
            }
        }
        return locked;
    }
}
