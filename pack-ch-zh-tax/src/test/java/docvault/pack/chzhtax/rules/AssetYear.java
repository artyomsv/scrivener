package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.PersonFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Made-up papers with chosen amounts, for the rules C04, C05 and C33 to C35. */
final class AssetYear {

    /** Field, optional row, amount or word, optional other currency, and "?" if unchecked. */
    private static final Pattern VALUE =
            Pattern.compile("(\\w+)(?:@(\\d+))?=(-?[\\d.]+|true|false)(?: ([A-Z]{3}))?(\\?)?");

    private Optional<String> issuer = Optional.empty();
    private final List<PersonFact> persons = new ArrayList<>();
    private final List<DocumentFact> documents = new ArrayList<>();
    private final Map<String, OwnEntry> entries = new LinkedHashMap<>();

    /** A couple that answered all questions of these lines. */
    static AssetYear couple() {
        return new AssetYear()
                .person(TestYear.PRIMARY, "PRIMARY", 1970)
                .person(TestYear.PARTNER, "PARTNER", 1970)
                .says("person1", TestYear.PRIMARY.toString())
                .says("full_year_zurich", "YES")
                .says("complete_assets", "YES");
    }

    /** A couple with one tax statement of a bank. */
    static AssetYear statement(String value, String incomeA, String incomeB, String claim) {
        return couple().paper(
                        "bank_tax_statement",
                        "tax_value_total=" + value,
                        "income_a=" + incomeA,
                        "income_b=" + incomeB,
                        "withholding_claim=" + claim);
    }

    /** A couple with one account. */
    static AssetYear interest(String gross, String tax) {
        return couple().paper(
                        "bank_interest_statement",
                        "tax_value=0.01",
                        "interest_gross=" + gross,
                        "withholding_tax=" + tax);
    }

    AssetYear person(UUID personId, String role, int birthYear) {
        persons.add(new PersonFact(personId, role, Optional.of(birthYear)));
        return this;
    }

    /** For all papers that follow. Without it, each paper has its own issuer. */
    AssetYear issuer(String name) {
        issuer = Optional.of(name);
        return this;
    }

    AssetYear paper(String type, String... values) {
        return paperOf(Optional.of(TestYear.PRIMARY), type, values);
    }

    /** A tax statement that says nothing else is one without barcode pages. */
    AssetYear paperOf(Optional<UUID> person, String type, String... values) {
        boolean isSilent =
                type.equals("bank_tax_statement")
                        && Stream.of(values).noneMatch(value -> value.startsWith("e_statement"));
        return written(
                person,
                type,
                Stream.concat(
                                Stream.of(values),
                                isSilent ? Stream.of("e_statement=false") : Stream.of())
                        .toList());
    }

    /**
     * A tax statement with 1.00 in each total.
     *
     * @param words what it says about its barcode pages, with a space between two values
     */
    AssetYear statementAsWritten(String words) {
        List<String> values =
                new ArrayList<>(
                        List.of(
                                "tax_value_total=1.00",
                                "income_a=1.00",
                                "income_b=1.00",
                                "withholding_claim=0.35",
                                "debt_total=1.00"));
        Stream.of(words.split(" ")).filter(word -> !word.isEmpty()).forEach(values::add);
        return written(Optional.of(TestYear.PRIMARY), "bank_tax_statement", values);
    }

    private AssetYear written(Optional<UUID> person, String type, List<String> values) {
        String name = "TEST-paper-" + documents.size();
        List<ValueFact> facts = new ArrayList<>();
        for (String value : values) {
            facts.add(value(name + "-" + facts.size(), value));
        }
        documents.add(
                new DocumentFact(
                        TestYear.id(name),
                        "ch-zh-tax." + type,
                        person,
                        Optional.of(issuer.orElse(name + "-issuer")),
                        true,
                        facts));
        return this;
    }

    AssetYear document(DocumentFact document) {
        documents.add(document);
        return this;
    }

    private static ValueFact value(String name, String written) {
        Matcher parts = VALUE.matcher(written);
        if (!parts.matches()) {
            throw new IllegalArgumentException(written);
        }
        ValueType type = type(parts.group(1));
        boolean word = type != ValueType.MONEY;
        String currency = Optional.ofNullable(parts.group(4)).orElse("CHF");
        return new ValueFact(
                TestYear.id(name),
                "ch-zh-tax." + parts.group(1),
                type,
                parts.group(3),
                word
                        ? Optional.empty()
                        : Optional.of(new Money(new BigDecimal(parts.group(3)), currency)),
                parts.group(5) == null ? ValueState.CHECKED : ValueState.MACHINE,
                Optional.empty(),
                Optional.ofNullable(parts.group(2)).map(Integer::valueOf));
    }

    private static ValueType type(String field) {
        if (field.equals("e_statement")) {
            return ValueType.YES_NO;
        }
        return field.endsWith("_last4") || field.endsWith("_year")
                ? ValueType.IDENTIFIER
                : ValueType.MONEY;
    }

    AssetYear says(String shortId, String text) {
        return entry(shortId, Optional.empty(), Optional.of(text));
    }

    AssetYear amount(String shortId, String amount) {
        return amount(shortId, amount, "CHF");
    }

    AssetYear amount(String shortId, String amount, String currency) {
        return entry(
                shortId,
                Optional.of(new Money(new BigDecimal(amount), currency)),
                Optional.empty());
    }

    AssetYear without(String shortId) {
        entries.remove(shortId);
        return this;
    }

    private AssetYear entry(String shortId, Optional<Money> amount, Optional<String> text) {
        String fieldId = OwnForms.PREFIX + shortId;
        entries.put(shortId, new OwnEntry(fieldId, amount, text, Optional.empty()));
        return this;
    }

    YearFacts facts() {
        return new YearFacts(2026, persons, documents);
    }

    List<OwnEntry> entries() {
        return List.copyOf(entries.values());
    }

    /** With the real rules, and as if somebody had confirmed all constants. */
    Map<String, GuideField> guide() {
        return TestRules.guide(new Confirmed(), facts(), entries());
    }

    /** The digits of a line, or a bar if it has no amount. */
    String amountOf(String line) {
        return digits(guide().get(line));
    }

    GuideFieldState stateOf(String line) {
        return guide().get(line).state();
    }

    /** The short key of the note, or an empty text. */
    String noteOf(String line) {
        return note(guide().get(line));
    }

    /** The entries of a list, in the order of the guide. */
    List<GuideField> list(ListColumn column) {
        return new GuideBuilder(new Confirmed(), facts(), entries())
                .sections().stream()
                        .flatMap(section -> section.fields().stream())
                        .filter(field -> field.nameKey().equals(column.line().nameKey()))
                        .toList();
    }

    static String digits(GuideField field) {
        return field.amount().map(money -> money.amount().toPlainString()).orElse("-");
    }

    static String note(GuideField field) {
        return field.noteKey().map(key -> key.replace("ch-zh-tax.note.", "")).orElse("");
    }

    static void assertReady(AssetYear year, String line, String amount) {
        assertEquals(amount, year.amountOf(line), line);
        assertEquals(GuideFieldState.READY, year.stateOf(line), line);
    }

    static void assertDoubt(AssetYear year, String line, String note) {
        assertEquals(GuideFieldState.NEEDS_CHECK, year.stateOf(line), line);
        assertEquals(note, year.noteOf(line), line);
    }

    private record Confirmed() implements RuleSet {

        private static final Rules2026 REAL = new Rules2026();

        @Override
        public List<RuleConstant> constants() {
            return REAL.constants().stream()
                    .map(constant ->
                            new RuleConstant(
                                    constant.id(),
                                    constant.year(),
                                    constant.column(),
                                    constant.value(),
                                    constant.unit(),
                                    constant.sourceNeedId(),
                                    constant.sourcePlace(),
                                    constant.readOn(),
                                    Status.CONFIRMED))
                    .toList();
        }

        @Override
        public List<FormSection> sections() {
            return REAL.sections();
        }

        @Override
        public List<LineInputs> inputs() {
            return REAL.inputs();
        }

        @Override
        public List<AttachmentRule> attachments() {
            return REAL.attachments();
        }

        @Override
        public OpenRules open() {
            return REAL.open();
        }

        @Override
        public List<ListEntry> listEntries(YearFacts facts) {
            return REAL.listEntries(facts);
        }

        @Override
        public List<Formula> formulas() {
            return REAL.formulas();
        }
    }
}
