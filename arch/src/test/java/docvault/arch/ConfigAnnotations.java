package docvault.arch;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The configuration keys that Java code reads through annotations, with their defaults. */
final class ConfigAnnotations {

    /** The value is empty when the code gives no default. */
    record Entry(String key, Optional<String> value, int place) {}

    private static final Pattern PROPERTY = Pattern.compile("@ConfigProperty\\s*\\(([^)]*)\\)");

    private static final Pattern NAME = Pattern.compile("\\bname\\s*=\\s*\"([^\"]*)\"");

    private static final Pattern VALUE = Pattern.compile("\\bdefaultValue\\s*=\\s*\"([^\"]*)\"");

    private static final Pattern MAPPING =
            Pattern.compile("@ConfigMapping\\s*\\([^)]*\\bprefix\\s*=\\s*\"([^\"]+)\"");

    /** A method without parameters, below annotations in any order. */
    private static final Pattern MAPPED =
            Pattern.compile(
                    "((?:@\\w+(?:\\(\"[^\"]*\"\\))?\\s+)+)[\\w.<>]+\\s+(\\w+)\\s*\\(\\s*\\)");

    private static final Pattern WITH_NAME = Pattern.compile("@WithName\\(\"([^\"]*)\"\\)");

    private static final Pattern WITH_DEFAULT = Pattern.compile("@WithDefault\\(\"([^\"]*)\"\\)");

    private ConfigAnnotations() {}

    /** Only the direct methods of a mapping are read, not those of an interface inside of it. */
    static List<Entry> read(String code) {
        List<Entry> entries = new ArrayList<>();
        Matcher property = PROPERTY.matcher(code);
        while (property.find()) {
            String content = property.group(1);
            first(NAME, content)
                    .map(name -> new Entry(name, first(VALUE, content), property.start()))
                    .ifPresent(entries::add);
        }
        Matcher mapping = MAPPING.matcher(code);
        if (mapping.find()) {
            Matcher mapped = MAPPED.matcher(code);
            while (mapped.find()) {
                String marks = mapped.group(1);
                String name = first(WITH_NAME, marks).orElse(inKey(mapped.group(2)));
                String key = mapping.group(1) + "." + name;
                entries.add(new Entry(key, first(WITH_DEFAULT, marks), mapped.start()));
            }
        }
        return entries;
    }

    /** "maxPacket" is "max-packet" in a key. */
    private static String inKey(String method) {
        return method.replaceAll("([A-Z])", "-$1").toLowerCase(Locale.ROOT);
    }

    private static Optional<String> first(Pattern pattern, String text) {
        Matcher found = pattern.matcher(text);
        return found.find() ? Optional.of(found.group(1)) : Optional.empty();
    }
}
