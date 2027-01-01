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

/** A made-up return with the papers of form 365. */
final class PremiumCase {

    private final List<PersonFact> persons = new ArrayList<>();
    private final List<DocumentFact> documents = new ArrayList<>();
    private final Map<String, OwnEntry> entries = new LinkedHashMap<>();
    private Optional<String> issuer = Optional.empty();

    /** One person with a pension fund. */
    static PremiumCase single() {
        return new PremiumCase()
                .person(TestYear.PRIMARY, "PRIMARY", 1970)
                .says("person1", TestYear.PRIMARY.toString())
                .says("pension_fund_p1", "YES");
    }

    static PremiumCase couple() {
        return single().person(TestYear.PARTNER, "PARTNER", 1970).says("pension_fund_p2", "YES");
    }

    PremiumCase person(UUID id, String role, int born) {
        persons.add(new PersonFact(id, role, Optional.of(born)));
        return this;
    }

    PremiumCase child(int born) {
        UUID id = TestYear.id("TEST-child-" + persons.size());
        String before =
                Optional.ofNullable(entries.get(ChildUpkeep.ENTRY))
                        .flatMap(OwnEntry::text)
                        .map(text -> text + ",")
                        .orElse("");
        return person(id, "CHILD", born)
                .says("shared_custody", "NO")
                .says(ChildUpkeep.ENTRY, before + id + "=YES");
    }

    PremiumCase supported() {
        return person(TestYear.id("TEST-other-" + persons.size()), "OTHER", 1970);
    }

    PremiumCase says(String entry, String text) {
        return entry(entry, Optional.empty(), Optional.of(text));
    }

    PremiumCase own(String entry, String amount) {
        return entry(
                entry, Optional.of(new Money(new BigDecimal(amount), "CHF")), Optional.empty());
    }

    PremiumCase without(String entry) {
        entries.remove(entry);
        return this;
    }

    private PremiumCase entry(String id, Optional<Money> amount, Optional<String> text) {
        entries.put(id, new OwnEntry(OwnForms.PREFIX + id, amount, text, Optional.empty()));
        return this;
    }

    /** For all papers that follow. Without it, each paper has its own issuer. */
    PremiumCase issuer(String name) {
        issuer = Optional.of(name);
        return this;
    }

    PremiumCase health(String amount) {
        return paper("health_premiums", Map.of("premiums_health", "CHF " + amount));
    }

    PremiumCase paper(String type, Map<String, String> values) {
        return paper(type, TestYear.PRIMARY, values);
    }

    /**
     * Adds a paper with checked values.
     *
     * @param values by the short ID of the field. A currency before the number makes it an amount
     */
    PremiumCase paper(String type, UUID person, Map<String, String> values) {
        String name = "TEST-premium-" + documents.size();
        documents.add(
                new DocumentFact(
                        TestYear.id(name),
                        "ch-zh-tax." + type,
                        Optional.of(person),
                        Optional.of(issuer.orElse(name + "-issuer")),
                        true,
                        values.entrySet().stream()
                                .map(entry -> value(name, entry.getKey(), entry.getValue()))
                                .toList()));
        return this;
    }

    /** For a paper that has a field twice. */
    PremiumCase paper(TestPaper paper) {
        documents.add(paper.build());
        return this;
    }

    private static ValueFact value(String paper, String field, String text) {
        boolean money = text.matches("[A-Z]{3} .*");
        ValueType word =
                text.equals("true") || text.equals("false") ? ValueType.YES_NO : ValueType.TEXT;
        return new ValueFact(
                TestYear.id(paper + field),
                "ch-zh-tax." + field,
                money ? ValueType.MONEY : word,
                text,
                money
                        ? Optional.of(
                                new Money(new BigDecimal(text.substring(4)), text.substring(0, 3)))
                        : Optional.empty(),
                ValueState.CHECKED,
                Optional.empty(),
                Optional.empty());
    }

    List<ValueFact> values() {
        return documents.stream().flatMap(document -> document.values().stream()).toList();
    }

    ValueFact value(String field) {
        return values().stream()
                .filter(value -> value.fieldId().equals("ch-zh-tax." + field))
                .findFirst()
                .orElseThrow();
    }

    /** The guide with the constants as they are. */
    GuideField preliminary(String id) {
        return TestRules.guide(new Rules2026(), facts(Optional.empty()), entries()).get(id);
    }

    GuideField line(String id) {
        return line(id, Optional.empty());
    }

    GuideField lineWithout(String id, ValueFact checked) {
        return line(id, Optional.of(checked.valueId()));
    }

    private GuideField line(String id, Optional<UUID> unchecked) {
        return TestRules.guide(new ChildYear.Confirmed(), facts(unchecked), entries()).get(id);
    }

    private List<OwnEntry> entries() {
        return List.copyOf(entries.values());
    }

    private YearFacts facts(Optional<UUID> unchecked) {
        return new YearFacts(
                2026,
                persons,
                documents.stream()
                        .map(document ->
                                new DocumentFact(
                                        document.documentId(),
                                        document.documentTypeId(),
                                        document.personId(),
                                        document.issuer(),
                                        document.issuerChecked(),
                                        document.values().stream()
                                                .map(value -> read(value, unchecked))
                                                .toList()))
                        .toList());
    }

    private static ValueFact read(ValueFact value, Optional<UUID> unchecked) {
        return new ValueFact(
                value.valueId(),
                value.fieldId(),
                value.type(),
                value.text(),
                value.money(),
                unchecked.equals(Optional.of(value.valueId()))
                        ? ValueState.MACHINE
                        : ValueState.CHECKED,
                value.personId(),
                value.row());
    }

    static BigDecimal constant(String shortId) {
        return Constants2026.ALL.stream()
                .filter(constant -> constant.id().equals("ch-zh-tax.2026." + shortId))
                .findFirst()
                .orElseThrow()
                .value();
    }

    void assertReady(BigDecimal amount, String id) {
        GuideField line = line(id);
        assertEquals(GuideFieldState.READY, line.state(), id + " " + line.noteKey());
        BigDecimal found = line.amount().orElseThrow().amount();
        assertEquals(0, amount.compareTo(found), id + ": " + amount + ", not " + found);
    }

    void assertReady(String amount, String id) {
        assertReady(new BigDecimal(amount), id);
    }

    /** The sum stays visible, and a person must look at it. */
    void assertTwice(String amount, String id) {
        GuideField line = line(id);
        assertEquals(GuideFieldState.NEEDS_CHECK, line.state(), id);
        assertEquals(Optional.of(GuideNotes.PAPER_TWICE), line.noteKey(), id);
        assertAmount(amount, id);
    }

    void assertAmount(String amount, String id) {
        BigDecimal found = line(id).amount().orElseThrow().amount();
        assertEquals(0, new BigDecimal(amount).compareTo(found), id + ": " + found);
    }

    void assertEmpty(String id) {
        assertEquals(GuideFieldState.EMPTY, line(id).state(), id);
    }

    /** Without an amount: a wrong number would look like an answer. */
    void assertOpen(String note, String... ids) {
        for (String id : ids) {
            GuideField line = line(id);
            assertEquals(GuideFieldState.NEEDS_CHECK, line.state(), id);
            assertEquals(Optional.of(note), line.noteKey(), id);
            assertEquals(Optional.empty(), line.amount(), id);
        }
    }
}
