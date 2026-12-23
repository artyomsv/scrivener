import com.google.gson.Gson;
import java.text.Collator;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.stream.IntStream;

/** The document entries of part 05, section 13, and one list call over all of them. */
final class Catalogue {
    record Money(String amount, String currency) {}

    record Value(String field, String text, Money money, String state, boolean dismissed) {}

    record Entry(String documentId, String uploadId, String valueSetId, int version, String name, String typeId,
            Integer year, String personId, String issuer, String nameState, List<Value> values, String readingState,
            String sha256, int firstPage, int lastPage, long uploadedAt, String reviewState) {}

    record Answer(int total, Map<String, Integer> counts, List<Entry> items) {}

    private Catalogue() {}

    static Entry make(int number, Pages pages, SplittableRandom random) {
        List<Value> values = IntStream.range(0, 8).mapToObj(i -> new Value("TEST-field-" + i, "0.01",
                new Money("0.01", "CHF"), "PROPOSED", false)).toList();
        return new Entry(id(random), id(random), id(random), 1,
                "TEST-" + number + " " + pages.word() + " " + pages.word(), "TEST-type-" + random.nextInt(30),
                1970 + random.nextInt(10), "TEST-person-" + random.nextInt(4), "TEST-issuer-" + random.nextInt(200),
                "PROPOSED", values, "READY", "0".repeat(64), 1, 5, number, random.nextBoolean() ? "OPEN" : "CHECKED");
    }

    private static String id(SplittableRandom random) {
        return new UUID(random.nextLong(), random.nextLong()).toString();
    }

    /** Filter by years and amount, sort by name with the German rules, count for the chips, first 50 as JSON. */
    static String list(Collection<Entry> all) {
        Map<String, Integer> counts = new HashMap<>();
        Collator german = Collator.getInstance(Locale.GERMAN);
        List<Entry> found = all.stream()
                .filter(entry -> entry.year() != null && entry.year() < 1979)
                .filter(entry -> entry.values().stream().anyMatch(value -> !value.dismissed()
                        && new java.math.BigDecimal(value.money().amount()).signum() > 0))
                .sorted(Comparator.comparing(Entry::name, german).thenComparing(Entry::documentId))
                .toList();
        for (Entry entry : found) {
            for (String key : List.of("y" + entry.year(), entry.typeId(), entry.personId(), entry.issuer(),
                    entry.reviewState())) {
                counts.merge(key, 1, Integer::sum);
            }
        }
        return new Gson().toJson(new Answer(found.size(), counts, found.subList(0, Math.min(50, found.size()))));
    }
}
