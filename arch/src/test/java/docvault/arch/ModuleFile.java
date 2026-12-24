package docvault.arch;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The dependencies that the Gradle file of a module names. */
final class ModuleFile {

    /**
     * The module or the library is empty when the entry names the other one. Both are empty when
     * the entry has a form that this class cannot read.
     */
    record Dependency(
            String configuration,
            String module,
            String library,
            boolean isFixture,
            Finding finding) {

        boolean isUnreadable() {
            return module.isEmpty() && library.isEmpty();
        }

        boolean isForTests() {
            return configuration.startsWith("test");
        }
    }

    private static final String CATALOGUE = "gradle/libs.versions.toml";

    private static final Pattern ENTRY =
            Pattern.compile(
                    "\\b(api|implementation|compileOnly|compileOnlyApi|runtimeOnly"
                            + "|annotationProcessor|errorprone"
                            + "|\\w+(?:Api|Implementation|CompileOnly|RuntimeOnly"
                            + "|AnnotationProcessor))\"?\\s*\\("
                            + "(?:\\s*(?:platform|enforcedPlatform|testFixtures)\\s*\\()*\\s*");

    private static final Pattern MODULE =
            Pattern.compile("project\\s*\\(\\s*(?:path\\s*=\\s*)?\":([\\w-]+)\"");

    /** Other forms that name a module, for example "projects.vaultCrypto". */
    private static final Pattern ANY_MODULE =
            Pattern.compile("\\bproject\\s*\\(|\\bprojects\\s*\\.");

    private static final Pattern ALIAS = Pattern.compile("libs((?:\\.\\w+)+)");

    private static final Pattern NAME = Pattern.compile("\"([\\w.-]+:[\\w.-]+)");

    private static final Pattern LIBRARY_LINE =
            Pattern.compile(
                    "(?m)^\\s*([\\w-]+)\\s*=\\s*(?:\\{.*\\bmodule\\s*=\\s*)?\"([^\":]+:[^\":]+)");

    private ModuleFile() {}

    static List<Dependency> dependencies(Repository repository, String module) {
        String path = Modules.buildFile(module);
        if (!repository.has(path)) {
            return List.of();
        }
        String code = repository.code(path);
        Map<String, String> libraries = libraries(repository);
        List<Dependency> found = new ArrayList<>();
        int modules = 0;
        Matcher entry = ENTRY.matcher(code);
        while (entry.find()) {
            Matcher target = MODULE.matcher(code).region(entry.end(), code.length());
            String name = target.lookingAt() ? target.group(1) : "";
            String library = name.isEmpty() ? library(code, entry.end(), libraries) : "";
            modules += name.isEmpty() ? 0 : 1;
            Finding finding = Finding.at(path, code, entry.start(), lineAt(code, entry.start()));
            boolean isFixture = entry.group().contains("testFixtures");
            found.add(new Dependency(entry.group(1), name, library, isFixture, finding));
        }
        if (ANY_MODULE.matcher(code).results().count() != modules) {
            Finding finding = new Finding(path, 1, "names a module in a form that is not known");
            found.add(new Dependency("", "", "", false, finding));
        }
        return List.copyOf(found);
    }

    private static String library(String code, int start, Map<String, String> libraries) {
        Matcher alias = ALIAS.matcher(code).region(start, code.length());
        if (alias.lookingAt()) {
            return libraries.getOrDefault(alias.group(1).substring(1), "");
        }
        Matcher name = NAME.matcher(code).region(start, code.length());
        return name.lookingAt() ? name.group(1) : "";
    }

    /** Gradle writes "-" and "_" of a name in the catalogue as ".". */
    private static Map<String, String> libraries(Repository repository) {
        Map<String, String> libraries = new HashMap<>();
        if (repository.has(CATALOGUE)) {
            Matcher line = LIBRARY_LINE.matcher(repository.code(CATALOGUE));
            while (line.find()) {
                libraries.put(line.group(1).replaceAll("[-_]", "."), line.group(2));
            }
        }
        return libraries;
    }

    private static String lineAt(String code, int start) {
        int end = code.indexOf('\n', start);
        return code.substring(start, end < 0 ? code.length() : end).strip();
    }
}
