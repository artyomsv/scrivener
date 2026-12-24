package docvault.arch;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the table of part 11, section 3 permits one workflow. An entry is "packages: write" for each
 * job, or "packages: write@build" for the job "build" only.
 */
record WorkflowRow(Set<String> rights, Set<String> environments) {

    static final String DOCUMENT = "docs/spec/11-ci-cd-and-release.md";

    private static final String HEAD = "| Workflow | More rights | Environment with secrets |\n";

    private static final String JOB = "`(?: in the job `([^`]+)`)?";

    private static final Pattern RIGHT = Pattern.compile("`([a-z-]+: [a-z]+)" + JOB);

    private static final Pattern ENVIRONMENT = Pattern.compile("`([a-z-]+)" + JOB);

    /** Empty when the table has no row for this file. Several rows for one file count together. */
    static Optional<WorkflowRow> of(String file, String document) {
        int start = document.indexOf(HEAD);
        if (start < 0) {
            throw new IllegalStateException("The table of the rights is not in " + DOCUMENT);
        }
        Set<String> rights = new HashSet<>();
        Set<String> environments = new HashSet<>();
        boolean found = false;
        for (String line :
                document.substring(start).lines().takeWhile(row -> row.startsWith("|")).toList()) {
            String[] cells = line.split("\\|", -1);
            if (cells[1].contains("`" + file + "`")) {
                found = true;
                collect(RIGHT, cells[2], rights);
                collect(ENVIRONMENT, cells[3], environments);
            }
        }
        return found
                ? Optional.of(new WorkflowRow(Set.copyOf(rights), Set.copyOf(environments)))
                : Optional.empty();
    }

    boolean permitsRight(String right, String job) {
        return rights.contains(right) || rights.contains(right + "@" + job);
    }

    boolean permitsEnvironment(String environment, String job) {
        return environments.contains(environment) || environments.contains(environment + "@" + job);
    }

    private static void collect(Pattern pattern, String cell, Set<String> entries) {
        Matcher matcher = pattern.matcher(cell);
        while (matcher.find()) {
            entries.add(
                    matcher.group(1) + (matcher.group(2) == null ? "" : "@" + matcher.group(2)));
        }
    }
}
