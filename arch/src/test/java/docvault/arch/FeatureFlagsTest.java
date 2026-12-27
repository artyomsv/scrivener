package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-ARC-20: a feature flag is off by default and younger than 90 days. So no file of the product or
 * of the deployment turns a flag on, and unfinished work does not stay for ever.
 */
class FeatureFlagsTest extends ArchitectureTest {

    private static final int MAX_DAYS = 90;

    private static final String LIST =
            "vault-service/src/main/java/docvault/service/ops/Features.java";

    private static final String CONFIG = "vault-service/src/main/resources/application.yml";

    private static final Pattern ENTRY = Pattern.compile("\\bnew\\s+Feature\\s*\\(");

    /** Name, date and reason. */
    private static final Pattern FORM =
            Pattern.compile(
                    "new\\s+Feature\\(\\s*\"([a-z][a-z0-9-]*)\",\\s*\"([^\"]*)\""
                            + ",\\s*\"([^\"]*)\"\\s*\\)");

    private static final Pattern YAML_LINE =
            Pattern.compile("^([ -]*)[\"']?([%\\w.-]+)[\"']?\\s*:(?:\\s+(.*))?$");

    /** The form of the environment, and of a file with one full name per line. */
    private static final Pattern FULL_NAME =
            Pattern.compile("(?i)\\bdocvault[._]features[._][\\w.-]+[\"']?\\s*[=:]\\s*(.*)$");

    /** The form of Kubernetes: the name in one line and its value in the next one. */
    private static final Pattern NAME_ENTRY =
            Pattern.compile("(?i)\\bname[\"']?\\s*:\\s*[\"']?docvault_features_");

    private static final Pattern VALUE_OFF =
            Pattern.compile("(?i)\\bvalue[\"']?\\s*:\\s*[\"']?false\\b");

    /** A flag may be on only in the profile of the tests. */
    private static final Pattern OTHER_PROFILE = Pattern.compile("^%(?!test\\.)\\w+\\.");

    private static final String GROUP = "docvault.features";

    @Override
    Rule rule() {
        LocalDate today = Repository.today();
        return new Rule(
                "T-ARC-20",
                FeatureFlagsTest::check,
                List.of(
                        new PlantedFault(CONFIG, "docvault:\n  features:\n    test-flag: true\n"),
                        new PlantedFault(
                                "deploy/local/compose.yml",
                                "      DOCVAULT_FEATURES_TEST_FLAG: \"true\"\n"),
                        entry("test-flag", today.minusDays(MAX_DAYS + 1).toString(), "TEST-reason"),
                        entry("test-flag", today.plusDays(1).toString(), "TEST-reason"),
                        entry("test-flag", "1970-13-01", "TEST-reason"),
                        entry("test-flag", today.toString(), " "),
                        new PlantedFault(
                                LIST, "List<Feature> ALL = List.of(new Feature(NAME, DAY));\n"),
                        new PlantedFault(LIST, "class A {}\n")),
                List.of());
    }

    private static PlantedFault entry(String name, String since, String reason) {
        return new PlantedFault(LIST, list(name, since, reason));
    }

    private static String list(String name, String since, String reason) {
        return "class A { List<Feature> ALL = List.of(new Feature(\"%s\", \"%s\", \"%s\")); }\n"
                .formatted(name, since, reason);
    }

    @Test
    void anEntryIsGoodUntilItsLastDay() {
        LocalDate last = Repository.today().minusDays(MAX_DAYS - 1);
        Repository good =
                Repository.empty().with(LIST, list("test-flag", last.toString(), "TEST-reason"));
        Repository old =
                Repository.empty()
                        .with(LIST, list("test-flag", last.minusDays(1).toString(), "TEST-reason"));

        assertEquals(List.of(), check(good));
        assertEquals(
                List.of("the flag test-flag is 90 days old or older"),
                check(old).stream().map(Finding::text).toList());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "docvault:\n  features:\n    test-flag: true",
                "docvault:\n  brand:\n    name: a\n  features:\n    b: false\n    test-flag: on",
                "docvault.features:\n  test-flag: 'true'",
                "docvault:\n  features.test-flag: ${TEST_VALUE:true}",
                "docvault:\n  features: { test-flag: true }",
                "\"%prod\":\n  docvault:\n    features:\n      test-flag: true",
                "docvault.features.test-flag: true",
                "docvault.features.test-flag=true",
                "- DOCVAULT_FEATURES_TEST_FLAG=true",
                "DOCVAULT_FEATURES_TEST_FLAG: \"true\"",
                "- name: DOCVAULT_FEATURES_TEST_FLAG\n  value: \"true\"",
                "- { name: DOCVAULT_FEATURES_TEST_FLAG, value: \"true\" }",
                "- name: DOCVAULT_FEATURES_TEST_FLAG\n  valueFrom:\n    key: TEST-key"
            })
    void aFlagThatIsOnIsFoundInEachForm(String text) {
        assertEquals(1, onInConfig(text).size(), text);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "docvault:\n  features:\n    test-flag: false",
                "docvault:\n  features:\n    test-flag: \"false\" # TEST-comment",
                "docvault:\n  features: {}\n  other:\n    test-flag: true",
                "# docvault.features.test-flag: true",
                "\"%test\":\n  docvault:\n    features:\n      test-flag: true",
                "DOCVAULT_FEATURES_TEST_FLAG: \"false\"",
                "- name: DOCVAULT_FEATURES_TEST_FLAG\n  value: \"false\"",
                "other:\n  features:\n    test-flag: true"
            })
    void otherLinesAreNoFault(String text) {
        assertEquals(List.of(), onInConfig(text));
    }

    private static List<Finding> onInConfig(String text) {
        return flagsThatAreOn(Repository.empty().with(CONFIG, text + "\n"));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>(flagsThatAreOn(repository));
        findings.addAll(wrongEntries(repository));
        return findings;
    }

    private static List<Finding> flagsThatAreOn(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.paths()) {
            boolean resources = path.contains("/src/main/resources/");
            if ((resources && path.matches(".*\\.(?:ya?ml|properties)"))
                    // A font is no text.
                    || (path.startsWith("deploy/") && !path.equals(LoginThemeTest.FONT))) {
                findings.addAll(flagsThatAreOn(path, repository.code(path)));
            }
        }
        return findings;
    }

    private static List<Finding> flagsThatAreOn(String path, String code) {
        List<Finding> findings = new ArrayList<>();
        TreeMap<Integer, String> open = new TreeMap<>();
        String[] lines = code.split("\n", -1);
        for (int index = 0; index < lines.length; index++) {
            String line = lines[index].stripTrailing();
            Matcher fullName = FULL_NAME.matcher(line);
            Matcher yaml = YAML_LINE.matcher(line);
            String next = index + 1 < lines.length ? lines[index + 1] : "";
            boolean on =
                    (fullName.find() && isOn(fullName.group(1)))
                            || (NAME_ENTRY.matcher(line).find()
                                    && !VALUE_OFF.matcher(line + "\n" + next).find());
            if (yaml.matches()) {
                open.tailMap(yaml.group(1).length(), true).clear();
                open.put(yaml.group(1).length(), yaml.group(2));
                String fullPath = String.join(".", open.values());
                String name = OTHER_PROFILE.matcher(fullPath).replaceFirst("");
                boolean isFlag = name.equals(GROUP) || name.startsWith(GROUP + ".");
                on = on || (isFlag && yaml.group(3) != null && isOn(yaml.group(3)));
            }
            if (on) {
                findings.add(new Finding(path, index + 1, line.strip()));
            }
        }
        return findings;
    }

    /** Everything but a plain "false" counts, also a value that comes from somewhere else. */
    private static boolean isOn(String value) {
        return !value.strip().matches("(?i)[\"']?false[\"']?|\\{\\s*}|");
    }

    private static List<Finding> wrongEntries(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        if (!repository.has(LIST)) {
            if (repository.has(Modules.buildFile(Modules.VAULT_SERVICE))) {
                findings.add(new Finding(LIST, 1, "the list of flags is not there"));
            }
            return findings;
        }
        String code = repository.code(LIST);
        if (!code.contains("List<Feature> ALL =")) {
            findings.add(new Finding(LIST, 1, "holds no list of flags"));
        }
        Matcher entry = ENTRY.matcher(code);
        while (entry.find()) {
            String fault = faultOf(code, entry.start());
            if (!fault.isEmpty()) {
                findings.add(Finding.at(LIST, code, entry.start(), fault));
            }
        }
        return findings;
    }

    private static String faultOf(String code, int start) {
        Matcher entry = FORM.matcher(code).region(start, code.length());
        if (!entry.lookingAt()) {
            return "a flag is not written as name, date and reason";
        }
        String flag = "the flag " + entry.group(1);
        if (entry.group(3).isBlank()) {
            return flag + " has no reason";
        }
        try {
            LocalDate since = LocalDate.parse(entry.group(2));
            LocalDate today = Repository.today();
            if (since.isAfter(today)) {
                return flag + " has a day that is not here yet";
            }
            boolean old = !since.isAfter(today.minusDays(MAX_DAYS));
            return old ? flag + " is " + MAX_DAYS + " days old or older" : "";
        } catch (DateTimeParseException e) {
            return flag + " has no real date";
        }
    }
}
