package docvault.arch;

import docvault.arch.SpecSection.Row;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * T-ARC-14: ErrorCode of vault-service has each code of README, section 11.2, and of its paths in
 * section 11.3, with its status, and no other one. FieldCode has the field codes of section 11.1.
 */
class ErrorStatusTest extends ArchitectureTest {

    private static final String FOLDER = "vault-service/src/main/java/docvault/service/web/";
    private static final String CODES = FOLDER + "ErrorCode.java";
    private static final String FIELDS = FOLDER + "FieldCode.java";

    private static final Pattern CONSTANT =
            Pattern.compile("(?m)^\\s*([A-Z][A-Z_]*)\\((\\d{3})\\b");
    private static final Pattern PLAIN = Pattern.compile("(?m)^\\s*([A-Z][A-Z_]*)[,;]$");
    private static final Pattern STATUS = Pattern.compile("\\d{3}");

    /** The codes that only the gateway sends are not in ErrorCode. */
    private static final Pattern PATH_OF_THE_SERVICE = Pattern.compile("`/(?:internal|job)\\b");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-14",
                ErrorStatusTest::check,
                List.of(
                        new PlantedFault(CODES, "enum ErrorCode {\n    NOT_FOUND(404);\n}\n"),
                        new PlantedFault(FIELDS, "enum FieldCode {\n    REQUIRED;\n}\n")),
                List.of());
    }

    private static List<Finding> check(Repository repository) {
        Map<String, String> codes = new TreeMap<>();
        for (Row row : SpecSection.of(repository, NameLists.README, "### 11.2 ").rows()) {
            Matcher status = STATUS.matcher(row.cells().getFirst());
            if (status.find()) {
                codes.put(SpecSection.codes(row.cells().get(1)).getFirst(), status.group());
            }
        }
        for (Row row : SpecSection.of(repository, NameLists.README, "### 11.3 ").rows()) {
            if (PATH_OF_THE_SERVICE.matcher(row.cells().getLast()).find()) {
                codes.put(
                        SpecSection.codes(row.cells().get(1)).getFirst(),
                        row.cells().getFirst().strip());
            }
        }
        Map<String, String> fields = new TreeMap<>();
        for (String line : SpecSection.of(repository, NameLists.README, "### 11.1 ").lines()) {
            int start = line.indexOf("Field codes: ");
            if (start >= 0) {
                SpecSection.codes(line.substring(start)).forEach(code -> fields.put(code, ""));
            }
        }
        List<Finding> findings = new ArrayList<>();
        compare(findings, repository, CODES, CONSTANT, codes);
        compare(findings, repository, FIELDS, PLAIN, fields);
        return findings;
    }

    private static void compare(
            List<Finding> findings,
            Repository repository,
            String path,
            Pattern form,
            Map<String, String> specified) {
        Map<String, String> listed = new TreeMap<>();
        Matcher constant = form.matcher(repository.code(path));
        while (constant.find()) {
            String status = constant.groupCount() > 1 ? constant.group(2) : "";
            listed.put(constant.group(1).toLowerCase(Locale.ROOT), status);
        }
        if (specified.isEmpty() || !specified.equals(listed)) {
            String text = "has " + listed + ". README, section 11, has " + specified;
            findings.add(new Finding(path, 1, text));
        }
    }
}
