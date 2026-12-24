package docvault.arch;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A file with versions that Dependabot must know, with its folder as dependabot.yml names it. */
record DependabotManifest(String path, String ecosystem, String folder) {

    private static final Pattern DOCKER = Pattern.compile("Dockerfile(\\..+)?|.+\\.Dockerfile");
    private static final Pattern PYTHON = Pattern.compile("requirements.*\\.(lock|txt)");
    private static final Pattern ACTION = Pattern.compile("action\\.ya?ml");

    static List<DependabotManifest> of(Repository repository) {
        return repository.pathsEndingWith("").stream()
                .map(DependabotManifest::of)
                .flatMap(Optional::stream)
                .toList();
    }

    private static Optional<DependabotManifest> of(String path) {
        if (path.startsWith(".github/workflows/")) {
            return Optional.of(new DependabotManifest(path, "github-actions", "/"));
        }
        int slash = path.lastIndexOf('/');
        String folder = "/" + path.substring(0, Math.max(slash, 0));
        return ecosystem(path.substring(slash + 1))
                .map(ecosystem -> new DependabotManifest(path, ecosystem, folder));
    }

    private static Optional<String> ecosystem(String name) {
        if (DOCKER.matcher(name).matches() && !name.endsWith(".dockerignore")) {
            return Optional.of("docker");
        }
        if (name.equals("package.json")) {
            return Optional.of("npm");
        }
        if (PYTHON.matcher(name).matches()) {
            return Optional.of("pip");
        }
        if (name.endsWith("gradle.lockfile")) {
            return Optional.of("gradle");
        }
        return ACTION.matcher(name).matches() ? Optional.of("github-actions") : Optional.empty();
    }

    /** True when this folder of an entry finds the file. */
    boolean isIn(String entryFolder, Repository repository) {
        String pattern = Pattern.quote(entryFolder).replace("*", "\\E[^/]*\\Q");
        return folder.matches(pattern)
                || (ecosystem.equals("gradle") && isIncludedBy(entryFolder, repository));
    }

    /** Dependabot reads a Gradle build with all modules and builds that its settings include. */
    private boolean isIncludedBy(String entryFolder, Repository repository) {
        String root = entryFolder.equals("/") ? "" : entryFolder.substring(1) + "/";
        String settings = root + "settings.gradle.kts";
        if (!folder.startsWith("/" + root) || !repository.pathsEndingWith("").contains(settings)) {
            return false;
        }
        String module = "\"" + folder.substring(1 + root.length()) + "\"";
        Matcher include =
                Pattern.compile("\\binclude(?:Build)?\\(([^)]*)\\)")
                        .matcher(repository.code(settings));
        while (include.find()) {
            if (include.group(1).contains(module)) {
                return true;
            }
        }
        return false;
    }
}
