package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.GuideField;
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
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** A made-up couple with children in 2026, for the rules C23, C30 and C31. */
final class ChildYear {

    private Optional<String> issuer = Optional.empty();
    private final List<PersonFact> persons = new ArrayList<>();
    private final List<DocumentFact> documents = new ArrayList<>();
    private final TestYear answers = new TestYear();
    private final Map<UUID, String> upkeep = new LinkedHashMap<>();

    /** Each question of the three rules is answered, but for the education of adult children. */
    static ChildYear couple() {
        return new ChildYear()
                .person(TestYear.PRIMARY, "PRIMARY", Optional.of(1970))
                .person(TestYear.PARTNER, "PARTNER", Optional.of(1970))
                .says("person1", TestYear.PRIMARY.toString())
                .says("shared_custody", "NO")
                .says("childcare_allowed", "YES");
    }

    static UUID child(int birthYear) {
        return TestYear.id("TEST-child-" + birthYear);
    }

    ChildYear born(int... birthYears) {
        for (int birthYear : birthYears) {
            person(child(birthYear), "CHILD", Optional.of(birthYear));
        }
        return this;
    }

    ChildYear person(UUID personId, String role, Optional<Integer> birthYear) {
        persons.add(new PersonFact(personId, role, birthYear));
        if (role.equals("CHILD")) {
            upkeep.put(personId, "YES");
        }
        return this;
    }

    /** The answer for one child, or none with an empty text. */
    ChildYear upkeep(int birthYear, String answer) {
        if (answer.isEmpty()) {
            upkeep.remove(child(birthYear));
        } else {
            upkeep.put(child(birthYear), answer);
        }
        return this;
    }

    ChildYear says(String shortId, String text) {
        answers.says(shortId, text);
        return this;
    }

    ChildYear without(String shortId) {
        answers.without(shortId);
        return this;
    }

    /** For all papers that follow. Without it, each paper has its own issuer. */
    ChildYear issuer(String name) {
        issuer = Optional.of(name);
        return this;
    }

    /** A paper that shows its parts. */
    ChildYear paper(UUID person, String total) {
        return paper(person, field("costs_flat", "false"), field("costs_total", total));
    }

    ChildYear paper(UUID person, ValueFact... values) {
        List<ValueFact> all = new ArrayList<>();
        for (ValueFact value : values) {
            UUID valueId = TestYear.id("TEST-value-" + documents.size() + "-" + all.size());
            all.add(copy(value, valueId, value.state()));
        }
        documents.add(
                new DocumentFact(
                        TestYear.id("TEST-paper-" + documents.size()),
                        "ch-zh-tax.childcare_statement",
                        Optional.ofNullable(person),
                        Optional.of(issuer.orElse("TEST-" + documents.size() + "-issuer")),
                        true,
                        all));
        return this;
    }

    static ValueFact field(String shortId, String text) {
        return field(shortId, text, null);
    }

    static ValueFact field(String shortId, String text, UUID person) {
        boolean isWord = shortId.equals("costs_flat");
        return new ValueFact(
                person == null ? TestYear.id("TEST-value") : person,
                "ch-zh-tax." + shortId,
                isWord ? ValueType.YES_NO : ValueType.MONEY,
                text,
                isWord ? Optional.empty() : Optional.of(new Money(new BigDecimal(text), "CHF")),
                ValueState.CHECKED,
                Optional.ofNullable(person),
                Optional.empty());
    }

    private static ValueFact copy(ValueFact value, UUID valueId, ValueState state) {
        return new ValueFact(
                valueId,
                value.fieldId(),
                value.type(),
                value.text(),
                value.money(),
                state,
                value.personId(),
                value.row());
    }

    List<UUID> valueIds() {
        return documents.stream()
                .flatMap(document -> document.values().stream())
                .map(ValueFact::valueId)
                .toList();
    }

    YearFacts facts() {
        return new YearFacts(2026, persons, documents);
    }

    YearFacts reversed() {
        return new YearFacts(
                2026,
                persons.reversed(),
                documents.reversed().stream()
                        .map(document -> with(document, document.values().reversed()))
                        .toList());
    }

    /** The same facts, but nobody checked this value. */
    YearFacts unchecked(UUID valueId) {
        return new YearFacts(
                2026,
                persons,
                documents.stream()
                        .map(document ->
                                with(
                                        document,
                                        document.values().stream()
                                                .map(value ->
                                                        value.valueId().equals(valueId)
                                                                ? copy(
                                                                        value,
                                                                        valueId,
                                                                        ValueState.MACHINE)
                                                                : value)
                                                .toList()))
                        .toList());
    }

    private static DocumentFact with(DocumentFact document, List<ValueFact> values) {
        return new DocumentFact(
                document.documentId(),
                document.documentTypeId(),
                document.personId(),
                document.issuer(),
                document.issuerChecked(),
                values);
    }

    List<OwnEntry> entries() {
        TestYear all = new TestYear();
        if (!upkeep.isEmpty()) {
            all.says(ChildUpkeep.ENTRY, text());
        }
        return Stream.concat(
                        all.entries().stream()
                                .filter(entry ->
                                        answers.entries().stream()
                                                .noneMatch(own ->
                                                        own.fieldId().equals(entry.fieldId()))),
                        answers.entries().stream())
                .toList();
    }

    private String text() {
        return upkeep.entrySet().stream()
                .map(answer -> answer.getKey() + "=" + answer.getValue())
                .collect(Collectors.joining(","));
    }

    GuideField line(String id) {
        return guide(facts()).get(id);
    }

    Map<String, GuideField> guide(YearFacts facts) {
        return TestRules.guide(new Confirmed(), facts, entries());
    }

    /** The real rules, as if somebody had confirmed each constant. Else no line could be ready. */
    record Confirmed() implements RuleSet {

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
        public List<Formula> formulas() {
            return REAL.formulas();
        }
    }
}
