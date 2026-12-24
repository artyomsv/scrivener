package docvault.arch;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One entry of e2e/quarantine.yaml with its line. This class reads only the form that the head of
 * the file names, like e2e/quarantine.ts. Each other line is a finding.
 */
record QuarantineEntry(
        int line, String file, String title, String issue, String reason, String until) {

    private static final Pattern ENTRY =
            Pattern.compile(
                    "(?m)^- file: (.+)\\n {2}title: (.+)\\n {2}issue: (.+)\\n {2}reason: (.+)\\n"
                            + " {2}until: (.+)$");

    private static final Pattern COMMENT = Pattern.compile("(?m)^[ \\t]*#.*$");

    static List<QuarantineEntry> read(String text) {
        String code = withoutComments(text);
        List<QuarantineEntry> entries = new ArrayList<>();
        Matcher entry = ENTRY.matcher(code);
        while (entry.find()) {
            entries.add(
                    new QuarantineEntry(
                            lineAt(code, entry.start()),
                            entry.group(1),
                            plain(entry.group(2)),
                            plain(entry.group(3)),
                            plain(entry.group(4)),
                            plain(entry.group(5))));
        }
        return List.copyOf(entries);
    }

    /** The first line that belongs to no entry. A file without an entry holds "[]". */
    static OptionalInt wrongLine(String text) {
        String code = withoutComments(text);
        if (code.strip().equals("[]")) {
            return OptionalInt.empty();
        }
        // The empty lines keep the place of all others.
        String rest = ENTRY.matcher(code).replaceAll(entry -> "\n".repeat(4));
        for (int at = 0; at < rest.length(); at++) {
            if (!Character.isWhitespace(rest.charAt(at))) {
                return OptionalInt.of(lineAt(rest, at));
            }
        }
        return OptionalInt.empty();
    }

    private static String withoutComments(String text) {
        return COMMENT.matcher(text).replaceAll("");
    }

    private static int lineAt(String text, int place) {
        return 1 + (int) text.substring(0, place).chars().filter(sign -> sign == '\n').count();
    }

    private static String plain(String value) {
        return value.replaceAll("^\"(.*)\"$", "$1");
    }
}
