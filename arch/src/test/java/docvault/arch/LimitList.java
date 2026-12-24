package docvault.arch;

import docvault.arch.SpecSection.Row;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The limits of README, section 14, and the configuration keys of sections 13.2 and 14. */
final class LimitList {

    enum Unit {
        SECONDS,
        BYTES,
        /** A number of things. A CPU counts as 1,000,000,000, as Docker counts it. */
        PLAIN
    }

    record Amount(Unit unit, BigDecimal number) {}

    /** The amounts have the order of the text, so the second key has the second amount. */
    record Limit(String text, List<Amount> amounts) {}

    private record Factor(Unit unit, String size) {}

    static final String PREFIX = "docvault.";

    private static final Pattern AMOUNT =
            Pattern.compile("(\\d(?:[\\d,]*\\d)?(?:\\.\\d+)?)\\s*([A-Za-z]+)?");

    private static final Pattern SIZE = Pattern.compile("(\\d+)([KMG]?)");

    private static final Map<String, Factor> UNITS =
            Map.ofEntries(
                    Map.entry("ms", new Factor(Unit.SECONDS, "0.001")),
                    Map.entry("s", new Factor(Unit.SECONDS, "1")),
                    Map.entry("min", new Factor(Unit.SECONDS, "60")),
                    Map.entry("h", new Factor(Unit.SECONDS, "3600")),
                    Map.entry("days", new Factor(Unit.SECONDS, "86400")),
                    Map.entry("bytes", new Factor(Unit.BYTES, "1")),
                    Map.entry("KiB", new Factor(Unit.BYTES, "1024")),
                    Map.entry("MiB", new Factor(Unit.BYTES, "1048576")),
                    Map.entry("GiB", new Factor(Unit.BYTES, "1073741824")),
                    Map.entry("MB", new Factor(Unit.BYTES, "1000000")),
                    Map.entry("GB", new Factor(Unit.BYTES, "1000000000")),
                    Map.entry("million", new Factor(Unit.PLAIN, "1000000")),
                    Map.entry("CPU", new Factor(Unit.PLAIN, "1000000000")));

    private final Map<String, Limit> byNumber = new TreeMap<>();
    private final Map<String, Limit> byKey = new TreeMap<>();
    private final List<String> groups = new ArrayList<>();

    static LimitList read(Repository repository) {
        LimitList list = new LimitList();
        for (Row row : SpecSection.of(repository, NameLists.README, "## 14. ").rows()) {
            Limit limit = new Limit(row.cells().get(2), amounts(row.cells().get(2)));
            list.byNumber.put(row.cells().getFirst(), limit);
            list.addKeys(row.cells().get(3), limit);
        }
        for (Row row : SpecSection.of(repository, NameLists.README, "### 13.2 ").rows()) {
            list.groups.addAll(SpecSection.codes(row.cells().getFirst()));
        }
        if (list.byKey.isEmpty() || list.groups.isEmpty()) {
            throw new IllegalStateException(NameLists.README + " has no limits or no keys");
        }
        return list;
    }

    /** A key like "runner.agent.*" has many values, and only its name is checked. */
    private void addKeys(String cell, Limit limit) {
        List<String> keys =
                SpecSection.codes(cell).stream().filter(code -> code.contains(".")).toList();
        for (int index = 0; index < keys.size(); index++) {
            if (keys.get(index).endsWith("*")) {
                groups.add(PREFIX + keys.get(index));
            } else {
                Amount amount = limit.amounts().get(index);
                byKey.put(PREFIX + keys.get(index), new Limit(limit.text(), List.of(amount)));
            }
        }
    }

    Optional<Limit> limit(String number) {
        return Optional.ofNullable(byNumber.get(number));
    }

    boolean knows(String key) {
        return byKey.containsKey(key) || groups.stream().anyMatch(group -> holds(group, key));
    }

    private static boolean holds(String group, String key) {
        return group.endsWith("*")
                ? key.startsWith(group.substring(0, group.length() - 1))
                : key.equals(group);
    }

    /** Empty when the key is no limit or has the default of the README. */
    Optional<String> wrongDefault(String key, String value) {
        Limit limit = byKey.get(key);
        if (limit == null) {
            return Optional.empty();
        }
        Amount right = limit.amounts().getFirst();
        boolean same =
                inConfiguration(right.unit(), value)
                        .filter(number -> number.compareTo(right.number()) == 0)
                        .isPresent();
        return same
                ? Optional.empty()
                : Optional.of(key + " is \"" + value + "\". The README says: " + limit.text());
    }

    private static List<Amount> amounts(String text) {
        List<Amount> amounts = new ArrayList<>();
        Matcher amount = AMOUNT.matcher(text);
        while (amount.find()) {
            String unit = amount.group(2) == null ? "" : amount.group(2);
            Factor factor = UNITS.getOrDefault(unit, new Factor(Unit.PLAIN, "1"));
            BigDecimal number = new BigDecimal(amount.group(1).replace(",", ""));
            amounts.add(new Amount(factor.unit(), number.multiply(new BigDecimal(factor.size()))));
        }
        return amounts;
    }

    /** Reads a value as Quarkus does: "15m" is a time, and "4M" is a size with the factor 1024. */
    private static Optional<BigDecimal> inConfiguration(Unit unit, String value) {
        String text = value.strip().toUpperCase(Locale.ROOT);
        try {
            return switch (unit) {
                case SECONDS -> Optional.of(seconds(text));
                case BYTES -> bytes(text);
                case PLAIN -> Optional.of(new BigDecimal(text));
            };
        } catch (NumberFormatException | DateTimeParseException e) {
            return Optional.empty();
        }
    }

    private static BigDecimal seconds(String text) {
        if (text.matches("\\d+")) {
            return new BigDecimal(text);
        }
        if (text.matches("\\d+MS")) {
            return new BigDecimal(text.replace("MS", "")).movePointLeft(3);
        }
        String days = text.matches("\\d+D") ? "P" + text : "PT" + text;
        Duration time = Duration.parse(text.startsWith("P") ? text : days);
        return BigDecimal.valueOf(time.toMillis()).movePointLeft(3);
    }

    private static Optional<BigDecimal> bytes(String text) {
        Matcher size = SIZE.matcher(text);
        if (!size.matches()) {
            return Optional.empty();
        }
        int power = "KMG".indexOf(size.group(2)) + (size.group(2).isEmpty() ? 0 : 1);
        return Optional.of(
                new BigDecimal(size.group(1)).multiply(BigDecimal.valueOf(1024).pow(power)));
    }
}
