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
 * The SQL in the texts of one Java file. SQL stands only in a private constant that joins nothing
 * but texts and constants of the same file, and the constant goes unchanged into a call.
 */
final class SqlTexts {

    private static final String OBJECT =
            "(?:unique\\s+)?(?:table|schema|role|policy|index|function|trigger|view|type|user"
                    + "|sequence|extension|database)\\b";

    /** The start of a statement, or a part that names a table of ours. */
    private static final Pattern SQL =
            Pattern.compile(
                    "^\\s*SELECT\\s|(?is)^\\s*(?:select\\b.*\\bfrom\\b|insert\\s+into\\s"
                            + "|update\\s+[\\w.]+\\s+(?:(?:as\\s+)?\\w+\\s+)?set\\s"
                            + "|delete\\s+from\\s"
                            + "|merge\\s+into\\s|with\\s+(?:recursive\\s+)?\\w+\\s+as\\b"
                            + "|(?:create|alter|drop|truncate|lock|grant|revoke)\\s+"
                            + OBJECT
                            + ")|(?is)\\b(?:from|join|into|update|table)\\s+"
                            + "(?:vault|session|corpus|audit|ops)\\.\\w");

    private static final Pattern CONSTANT =
            Pattern.compile(
                    "\\s*(private\\s+)?static\\s+final\\s+String\\s+(\\w+)\\s*=(.*)",
                    Pattern.DOTALL);

    /** Names and "+" only: no call, no bracket and no dot. */
    private static final Pattern JOINED = Pattern.compile("[\\w\\s+]*");

    private static final Pattern NAME = Pattern.compile("\\w+");

    /** A method that makes a new text. */
    private static final Pattern MAKES_TEXT =
            Pattern.compile("format|append|concat|join|insert|replace|valueOf|StringBuilder|of");

    /** What stands between two of ";", "{" and "}". */
    private record Statement(int start, int end) {}

    private final String path;
    private final String code;
    private final String bare;
    private final List<Statement> statements = new ArrayList<>();
    private final Map<String, String> constants = new HashMap<>();
    private final List<Finding> findings = new ArrayList<>();

    private SqlTexts(String path, String text) {
        this.path = path;
        this.code = Comments.remove(path, text);
        this.bare = Comments.removeWithTexts(text);
        int start = 0;
        for (int at = 0; at < bare.length(); at++) {
            if ("{};".indexOf(bare.charAt(at)) >= 0) {
                statements.add(new Statement(start, at));
                start = at + 1;
            }
        }
        for (Statement statement : statements) {
            Matcher constant = constantIn(statement);
            if (constant.matches()) {
                constants.put(constant.group(2), constant.group(3));
            }
        }
    }

    /** The places of all SQL, wherever it stands. */
    static List<Finding> all(String path, String text) {
        SqlTexts file = new SqlTexts(path, text);
        for (Statement statement : file.statements) {
            if (file.hasSql(statement)) {
                file.add(statement.start(), "has SQL");
            }
        }
        return file.findings;
    }

    /** The places where SQL is no constant or is joined with a value. */
    static List<Finding> joined(String path, String text) {
        SqlTexts file = new SqlTexts(path, text);
        Set<String> names = new HashSet<>();
        for (Statement statement : file.statements) {
            if (file.hasSql(statement)) {
                Matcher constant = file.constantIn(statement);
                if (!constant.matches() || constant.group(1) == null) {
                    file.add(statement.start(), "SQL stands in no private constant");
                } else if (!file.isFixed(constant.group(2), new HashSet<>())) {
                    file.add(statement.start(), constant.group(2) + " joins SQL with a value");
                } else {
                    names.add(constant.group(2));
                }
            }
        }
        names.forEach(file::checkUses);
        return file.findings;
    }

    private Matcher constantIn(Statement statement) {
        return CONSTANT.matcher(bare.substring(statement.start(), statement.end()));
    }

    private boolean hasSql(Statement statement) {
        int at = statement.start();
        while (at < statement.end()) {
            char sign = code.charAt(at);
            if (bare.charAt(at) == ' ' && (sign == '"' || sign == '\'')) {
                String quote = code.startsWith("\"\"\"", at) ? "\"\"\"" : String.valueOf(sign);
                int end = endOf(quote, at + quote.length());
                if (SQL.matcher(code.substring(at + quote.length(), end)).find()) {
                    return true;
                }
                at = end + quote.length();
            } else {
                at++;
            }
        }
        return false;
    }

    private int endOf(String quote, int start) {
        int at = start;
        while (!code.startsWith(quote, at)) {
            at += code.charAt(at) == '\\' ? 2 : 1;
        }
        return at;
    }

    private boolean isFixed(String name, Set<String> seen) {
        String value = constants.get(name);
        if (value == null || !JOINED.matcher(value).matches() || !seen.add(name)) {
            return false;
        }
        return NAME.matcher(value)
                .results()
                .allMatch(part -> isFixed(part.group(), new HashSet<>(seen)));
    }

    /** A constant with SQL is one whole argument of a call, or a part of another constant. */
    private void checkUses(String name) {
        Matcher use = Pattern.compile("\\b" + name + "\\b").matcher(bare);
        while (use.find()) {
            Statement statement = statementAt(use.start());
            if (!constantIn(statement).matches() && !isArgument(use.start(), use.end())) {
                add(use.start(), name + " is no plain argument of a call");
            }
        }
    }

    private Statement statementAt(int place) {
        return statements.stream()
                .filter(part -> part.start() <= place && place < part.end())
                .findFirst()
                .orElseThrow();
    }

    private boolean isArgument(int start, int end) {
        String before = bare.substring(0, start).stripTrailing();
        String after = bare.substring(end).stripLeading();
        if (!before.matches("(?s).*[(,?:]") || !after.matches("(?s)[),:].*")) {
            return false;
        }
        int at = before.length() - 1;
        int open = before.charAt(at) == '(' ? 1 : 0;
        while (open < 1 && at > 0) {
            at--;
            open += before.charAt(at) == '(' ? 1 : 0;
            open -= before.charAt(at) == ')' ? 1 : 0;
        }
        String call = before.substring(0, at).stripTrailing();
        String name = call.replaceFirst("(?s).*\\W", "");
        return !name.isEmpty() && !MAKES_TEXT.matcher(name).matches();
    }

    private void add(int place, String fault) {
        int at = place;
        while (at < bare.length() - 1 && Character.isWhitespace(code.charAt(at))) {
            at++;
        }
        findings.add(Finding.at(path, bare, at, fault));
    }
}
