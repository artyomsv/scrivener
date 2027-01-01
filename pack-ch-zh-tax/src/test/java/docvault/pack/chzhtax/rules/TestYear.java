package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.FieldDef;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.PersonFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.ZurichTaxPack;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Made-up facts of 2026. Each amount is CHF 0.01. */
final class TestYear {

    static final Money AMOUNT = new Money(new BigDecimal("0.01"), "CHF");

    static final UUID PRIMARY = id("TEST-primary");
    static final UUID PARTNER = id("TEST-partner");
    static final UUID CHILD = id("TEST-child");

    private static final ZurichTaxPack PACK = new ZurichTaxPack();

    private final List<PersonFact> persons = new ArrayList<>();
    private final List<DocumentFact> documents = new ArrayList<>();
    private final Map<String, OwnEntry> entries = new LinkedHashMap<>();

    static UUID id(String name) {
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }

    /** One person who said that she is person 1. */
    static TestYear single() {
        return new TestYear().person(PRIMARY, "PRIMARY").says("person1", PRIMARY.toString());
    }

    static TestYear couple() {
        return single().person(PARTNER, "PARTNER");
    }

    /** Each kind of paper, each value checked, each question answered. */
    static TestYear complete() {
        TestYear year =
                couple().person(CHILD, "CHILD").person(id("TEST-other"), "OTHER").allAnswers();
        for (UUID adult : List.of(PRIMARY, PARTNER)) {
            year.paper("salary_certificate", adult, Map.of("side_job", "false"))
                    .paper("salary_certificate", adult, Map.of("side_job", "true"))
                    .paper("daily_allowance", adult, Map.of("kind", "UNEMPLOYMENT"))
                    .paper("daily_allowance", adult, Map.of("kind", "MATERNITY"))
                    .paper("family_allowance", adult, Map.of())
                    .paper("pillar3a_certificate", adult, Map.of())
                    .paper("education_cost", adult, Map.of())
                    .paper("transport_pass", adult, Map.of());
        }
        for (String type :
                List.of(
                        "pension_fund_purchase",
                        "bank_tax_statement",
                        "bank_interest_statement",
                        "debt_statement",
                        "health_premiums",
                        "health_costs_overview",
                        "life_insurance_value",
                        "childcare_statement")) {
            year.paper(type, PRIMARY, Map.of());
        }
        year.paper("insurance_premium", PRIMARY, Map.of("premium_kind", "ACCIDENT"))
                .paper("insurance_premium", PRIMARY, Map.of("premium_kind", "LIFE"))
                .paper("donation_receipt", PRIMARY, Map.of("receiver_kind", "CHARITY"))
                .paper("donation_receipt", PRIMARY, Map.of("receiver_kind", "PARTY"));
        SubInputs2026.COST_GROUPS.forEach(group ->
                year.paper(
                        "medical_bill",
                        PRIMARY,
                        Map.of("cost_group", group, "in_insurer_overview", "false")));
        return year;
    }

    TestYear person(UUID personId, String role) {
        return person(personId, role, 1970);
    }

    TestYear person(UUID personId, String role, int birthYear) {
        persons.add(new PersonFact(personId, role, Optional.of(birthYear)));
        return this;
    }

    /** A paper with a checked value in each field. A yes or no is yes, if words has no other. */
    TestYear paper(String type, UUID person, Map<String, String> words) {
        String name = "TEST-" + documents.size();
        List<String> fieldIds =
                PACK.documentTypes().stream()
                        .filter(definition -> definition.id().equals("ch-zh-tax." + type))
                        .findFirst()
                        .orElseThrow()
                        .fieldIds();
        List<ValueFact> values =
                PACK.fields().stream()
                        .filter(field -> fieldIds.contains(field.id()))
                        .map(field -> value(field, id(name + field.id()), words))
                        .toList();
        return document(
                new DocumentFact(
                        id(name),
                        "ch-zh-tax." + type,
                        Optional.of(person),
                        Optional.of("TEST-issuer"),
                        true,
                        values));
    }

    TestYear document(DocumentFact document) {
        documents.add(document);
        return this;
    }

    private static ValueFact value(FieldDef field, UUID valueId, Map<String, String> words) {
        String shortId = field.id().substring("ch-zh-tax.".length());
        String text =
                switch (field.type()) {
                    case MONEY -> "0.01";
                    case YES_NO -> "true";
                    default -> "TEST-text";
                };
        return new ValueFact(
                valueId,
                field.id(),
                field.type(),
                words.getOrDefault(shortId, text),
                field.type() == ValueType.MONEY ? Optional.of(AMOUNT) : Optional.empty(),
                ValueState.CHECKED,
                Optional.empty(),
                Optional.empty());
    }

    TestYear says(String shortId, String text) {
        return entry(shortId, Optional.empty(), Optional.of(text));
    }

    TestYear amount(String shortId) {
        return entry(shortId, Optional.of(AMOUNT), Optional.empty());
    }

    TestYear without(String shortId) {
        entries.remove(shortId);
        return this;
    }

    private TestYear entry(String shortId, Optional<Money> amount, Optional<String> text) {
        String fieldId = OwnForms.PREFIX + shortId;
        entries.put(shortId, new OwnEntry(fieldId, amount, text, Optional.empty()));
        return this;
    }

    private TestYear allAnswers() {
        OwnForms.QUESTIONS.forEach((shortId, kind) -> {
            switch (kind) {
                case MONEY -> amount(shortId);
                case PERSON -> says(shortId, PRIMARY.toString());
                case COUNT, DECIMAL -> says(shortId, "1");
                case TRAVEL_KIND -> says(shortId, "CAR");
                case TRAVEL_REASON -> says(shortId, "HEALTH");
                case ASSET_COST_KIND -> says(shortId, "FLAT");
                case CHILD_UPKEEP -> says(shortId, CHILD + "=YES");
                case YES, YES_NO -> says(shortId, "YES");
            }
        });
        return says("part_time_p1", "NO")
                .says("part_time_p2", "NO")
                .says("shared_custody", "NO")
                .says("children_outside_household", "0");
    }

    List<ValueFact> values() {
        return documents.stream().flatMap(document -> document.values().stream()).toList();
    }

    YearFacts facts() {
        return new YearFacts(2026, persons, documents);
    }

    List<OwnEntry> entries() {
        return List.copyOf(entries.values());
    }

    /** The same facts, but nobody checked this value. */
    YearFacts unchecked(UUID valueId) {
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
                                                .map(value ->
                                                        value.valueId().equals(valueId)
                                                                ? unchecked(value)
                                                                : value)
                                                .toList()))
                        .toList());
    }

    private static ValueFact unchecked(ValueFact value) {
        return new ValueFact(
                value.valueId(),
                value.fieldId(),
                value.type(),
                value.text(),
                value.money(),
                ValueState.MACHINE,
                value.personId(),
                value.row());
    }
}
