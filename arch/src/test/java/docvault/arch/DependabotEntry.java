package docvault.arch;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One entry of dependabot.yml with its line. This class reads only the layout that Prettier writes
 * (ci/format.sh). Another layout gives an entry without its values, and that is a finding.
 */
record DependabotEntry(int line, String ecosystem, String text) {

    private static final Pattern START = Pattern.compile("(?m)^ {2}- package-ecosystem: (\\S+)$");
    private static final Pattern FOLDER = Pattern.compile("(?m)^ {4}directory: (\\S+)$");
    private static final Pattern FOLDERS =
            Pattern.compile("(?m)^ {4}directories:\\n((?: {6}- \\S+\\n)+)");
    private static final Pattern ITEM = Pattern.compile("- (\\S+)");
    private static final Pattern DAY =
            Pattern.compile("(?m)^ {6}interval: weekly\\n {6}day: (\\S+)$");
    private static final Pattern LIMIT =
            Pattern.compile("(?m)^ {4}open-pull-requests-limit: (\\d{1,4})$");
    private static final Pattern WAITING =
            Pattern.compile("(?m)^ {4}cooldown:\\n {6}default-days: (\\d{1,4})$");
    private static final Pattern IGNORE =
            Pattern.compile("(?m)^ {4}ignore:.*\\n(?: {5,}.*\\n|\\n)*");

    /** All entries of the file. The comments must be removed before. */
    static List<DependabotEntry> read(String code) {
        String text = code.replaceAll("(?m) +$", "") + "\n";
        List<DependabotEntry> entries = new ArrayList<>();
        Matcher start = START.matcher(text);
        boolean found = start.find();
        while (found) {
            int from = start.start();
            String ecosystem = plain(start.group(1));
            found = start.find();
            int to = found ? start.start() : text.length();
            int line = 1 + (int) text.substring(0, from).chars().filter(c -> c == '\n').count();
            entries.add(new DependabotEntry(line, ecosystem, text.substring(from, to)));
        }
        return List.copyOf(entries);
    }

    /** The folders as they are written: "/" is the top, and "*" stands for one name. */
    List<String> folders() {
        List<String> folders = new ArrayList<>();
        Matcher one = FOLDER.matcher(text);
        while (one.find()) {
            folders.add(plain(one.group(1)));
        }
        Matcher many = FOLDERS.matcher(text);
        while (many.find()) {
            Matcher item = ITEM.matcher(many.group(1));
            while (item.find()) {
                folders.add(plain(item.group(1)));
            }
        }
        return List.copyOf(folders);
    }

    /** The weekday of a weekly entry, or an empty text. */
    String day() {
        Matcher day = DAY.matcher(text);
        return day.find() ? plain(day.group(1)) : "";
    }

    OptionalInt limit() {
        return number(LIMIT);
    }

    OptionalInt waitingDays() {
        return number(WAITING);
    }

    /** The updates that Dependabot leaves out, as one line, or an empty text. */
    String leftOut() {
        Matcher ignore = IGNORE.matcher(text);
        return ignore.find() ? ignore.group().replaceAll("\\s+", " ").strip() : "";
    }

    /** True when one group takes all updates of this kind. */
    boolean hasGroupFor(String kind) {
        return Pattern.compile("(?m)^ {8}applies-to: " + kind + "\\n {8}patterns: \\[\"\\*\"\\]$")
                .matcher(text)
                .find();
    }

    private OptionalInt number(Pattern pattern) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find()
                ? OptionalInt.of(Integer.parseInt(matcher.group(1)))
                : OptionalInt.empty();
    }

    private static String plain(String value) {
        return value.replace("\"", "");
    }
}
