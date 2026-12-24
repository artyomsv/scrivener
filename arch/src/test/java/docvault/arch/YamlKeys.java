package docvault.arch;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The full names of the keys in a configuration file, for example "docvault.brand.name". */
final class YamlKeys {

    record Entry(String key, String value, int line) {}

    private static final Pattern LINE =
            Pattern.compile("^( *)[\"']?([%\\w.-]+)[\"']?\\s*:(?:\\s+(.*))?$");

    private YamlKeys() {}

    /** Each key with a value. The code has no comments. */
    static List<Entry> read(String code) {
        List<Entry> entries = new ArrayList<>();
        TreeMap<Integer, String> open = new TreeMap<>();
        List<String> lines = code.lines().map(String::stripTrailing).toList();
        for (int index = 0; index < lines.size(); index++) {
            Matcher line = LINE.matcher(lines.get(index));
            if (line.matches()) {
                open.tailMap(line.group(1).length(), true).clear();
                open.put(line.group(1).length(), line.group(2));
                if (line.group(3) != null) {
                    String value = line.group(3).strip().replaceAll("^([\"'])(.*)\\1$", "$2");
                    entries.add(new Entry(String.join(".", open.values()), value, index + 1));
                }
            }
        }
        return entries;
    }
}
