package docvault.arch;

import docvault.arch.SpecSection.Row;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The names that README.md permits. All words and codes are in upper case, as in an enum.
 *
 * @param tables with their schema
 * @param words one set for each row, table and line of README, sections 9 and 10, and one for the
 *     minimum states of section 8
 * @param enums the permitted constants of the enums with a fixed name
 */
record NameLists(Set<String> tables, List<Set<String>> words, Map<String, Set<String>> enums) {

    static final String README = "docs/spec/README.md";
    static final String ERROR_CODE = "ErrorCode";

    private static final Pattern WORD = Pattern.compile("[A-Z][A-Z0-9_]*");
    private static final Pattern CODE = Pattern.compile("[a-z][a-z0-9_]*");
    private static final Pattern TABLE = Pattern.compile("[a-z_]+\\.[a-z_]+");

    static NameLists read(Repository repository) {
        Set<String> errors = new LinkedHashSet<>(column(repository, "### 11.2 ", 1, CODE));
        errors.addAll(column(repository, "### 11.3 ", 1, CODE));
        List<Set<String>> words = new ArrayList<>(words(repository, "## 9. "));
        words.addAll(words(repository, "## 10. "));
        words.add(column(repository, "## 8. ", 0, WORD));
        return new NameLists(
                column(repository, "## 7. ", 0, TABLE),
                words,
                Map.of(
                        "JobType",
                        column(repository, "### 10.1 ", 0, WORD),
                        "JobState",
                        column(repository, "### 10.2 ", 0, WORD),
                        "FailureCode",
                        column(repository, "### 10.3 ", 0, CODE),
                        "NormalEnd",
                        inLines(repository, "### 10.3 ", "End codes ", CODE),
                        ERROR_CODE,
                        errors,
                        "AccessAction",
                        inLines(repository, "## 18. ", "", WORD)));
    }

    /** The words that do not stand with the others in one list, or nothing. */
    Set<String> unknown(Set<String> used) {
        Set<String> fewest = used;
        for (Set<String> list : words) {
            Set<String> rest = new LinkedHashSet<>(used);
            rest.removeAll(list);
            if (rest.size() < fewest.size()) {
                fewest = rest;
            }
        }
        return fewest;
    }

    private static Set<String> column(
            Repository repository, String heading, int number, Pattern form) {
        Set<String> names = new LinkedHashSet<>();
        for (Row row : SpecSection.of(repository, README, heading).rows()) {
            names.addAll(names(row.cells().get(number), form));
        }
        return notEmpty(heading, names);
    }

    private static Set<String> inLines(
            Repository repository, String heading, String start, Pattern form) {
        Set<String> names =
                SpecSection.of(repository, README, heading).lines().stream()
                        .filter(line -> line.startsWith(start))
                        .flatMap(line -> names(line, form).stream())
                        .collect(Collectors.toCollection(LinkedHashSet::new));
        return notEmpty(heading, names);
    }

    /** The first column of a table is a list, and so is each line. */
    private static List<Set<String>> words(Repository repository, String heading) {
        SpecSection section = SpecSection.of(repository, README, heading);
        List<Set<String>> lists = new ArrayList<>();
        for (String line : section.lines()) {
            lists.add(names(line, WORD));
        }
        Set<String> table = new LinkedHashSet<>();
        int last = 0;
        for (Row row : section.rows()) {
            if (row.line() != last + 1) {
                table = new LinkedHashSet<>();
                lists.add(table);
            }
            table.addAll(names(row.cells().getFirst(), WORD));
            last = row.line();
        }
        lists.removeIf(Set::isEmpty);
        return lists;
    }

    private static Set<String> names(String text, Pattern form) {
        boolean upper = form != TABLE;
        return SpecSection.codes(text).stream()
                .filter(code -> form.matcher(code).matches())
                .map(code -> upper ? code.toUpperCase(Locale.ROOT) : code)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static Set<String> notEmpty(String heading, Set<String> names) {
        if (names.isEmpty()) {
            throw new IllegalStateException(README + " has no names in section " + heading);
        }
        return names;
    }
}
