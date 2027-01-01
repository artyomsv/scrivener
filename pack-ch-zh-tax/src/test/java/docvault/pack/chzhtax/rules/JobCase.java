package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/** A made-up couple in which one person has a job. All constants count as confirmed. */
final class JobCase {

    private static final Map<String, String> MAIN_JOB =
            Map.of("side_job", "false", "free_transport", "false", "canteen", "false");

    private final Who who;
    private final TestYear year;
    private final List<OwnEntry> amounts = new ArrayList<>();
    private final Set<String> missing = new HashSet<>();
    private final Set<String> unchecked = new HashSet<>();

    JobCase(Who who, TestYear year) {
        this.who = who;
        this.year = year;
    }

    /** A checked certificate of a main job, without a cross in F and G. */
    static JobCase of(Who who) {
        return withoutCertificate(who).certificate(Map.of());
    }

    static JobCase withoutCertificate(Who who) {
        return new JobCase(who, TestYear.couple());
    }

    static BigDecimal constant(String shortId) {
        return Constants2026.ALL.stream()
                .filter(constant -> constant.id().equals("ch-zh-tax.2026." + shortId))
                .findFirst()
                .orElseThrow()
                .value();
    }

    JobCase certificate(Map<String, String> changes) {
        Map<String, String> words = new HashMap<>(MAIN_JOB);
        words.putAll(changes);
        year.paper("salary_certificate", person(), words);
        return this;
    }

    JobCase paper(TestPaper paper) {
        year.document(paper.build());
        return this;
    }

    JobCase pass(String name, BigDecimal amount, String currency) {
        ValueFact cost =
                new ValueFact(
                        TestYear.id("TEST-cost-" + name),
                        "ch-zh-tax.amount",
                        ValueType.MONEY,
                        amount.toPlainString(),
                        Optional.of(new Money(amount, currency)),
                        ValueState.CHECKED,
                        Optional.empty(),
                        Optional.empty());
        year.document(
                new DocumentFact(
                        TestYear.id("TEST-pass-" + name),
                        "ch-zh-tax.transport_pass",
                        Optional.of(person()),
                        Optional.of("TEST-" + name + "-issuer"),
                        true,
                        List.of(cost)));
        return this;
    }

    JobCase says(String name, String text) {
        year.says(who.own(name), text);
        return this;
    }

    JobCase amount(String name, BigDecimal amount) {
        amounts.add(
                new OwnEntry(
                        OwnForms.PREFIX + who.own(name),
                        Optional.of(new Money(amount, "CHF")),
                        Optional.empty(),
                        Optional.empty()));
        return this;
    }

    /** No paper has this field. */
    JobCase missing(String field) {
        missing.add("ch-zh-tax." + field);
        return this;
    }

    JobCase unchecked(String field) {
        unchecked.add("ch-zh-tax." + field);
        return this;
    }

    static JobCase by(Who who, String kind) {
        return JobCase.of(who).says("travel_kind", kind);
    }

    static JobCase vehicle(Who who, String kind, String days, String km) {
        return by(who, kind)
                .says("travel_days", days)
                .says("travel_km_per_day", km)
                .says("travel_reason", "NO_PUBLIC_TRANSPORT");
    }

    static Optional<Money> francs(BigDecimal amount) {
        return Optional.of(new Money(amount, "CHF"));
    }

    static void assertReady(BigDecimal amount, GuideField line) {
        assertEquals(francs(amount.setScale(0, RoundingMode.UNNECESSARY)), line.amount());
        assertEquals(GuideFieldState.READY, line.state());
    }

    static void assertCheck(String note, GuideField line) {
        assertEquals(GuideFieldState.NEEDS_CHECK, line.state());
        assertEquals(Optional.of(note), line.noteKey());
    }

    static void assertNoAmount(String note, GuideField line) {
        assertCheck(note, line);
        assertEquals(Optional.empty(), line.amount());
    }

    private UUID person() {
        return who == Who.TWO ? TestYear.PARTNER : TestYear.PRIMARY;
    }

    YearFacts facts() {
        YearFacts facts = year.facts();
        return new YearFacts(
                facts.year(),
                facts.persons(),
                facts.documents().stream()
                        .map(document ->
                                new DocumentFact(
                                        document.documentId(),
                                        document.documentTypeId(),
                                        document.personId(),
                                        document.issuer(),
                                        document.issuerChecked(),
                                        document.values().stream()
                                                .filter(value -> !missing.contains(value.fieldId()))
                                                .map(this::withState)
                                                .toList()))
                        .toList());
    }

    private ValueFact withState(ValueFact value) {
        return new ValueFact(
                value.valueId(),
                value.fieldId(),
                value.type(),
                value.text(),
                value.money(),
                unchecked.contains(value.fieldId()) ? ValueState.MACHINE : value.state(),
                value.personId(),
                value.row());
    }

    List<OwnEntry> entries() {
        return Stream.concat(year.entries().stream(), amounts.stream()).toList();
    }

    /**
     * @param line the last part of the code: 4 is line 204 of person 1 and line 224 of person 2
     */
    GuideField line(int line, Column column) {
        return line(new RealRules(Status.CONFIRMED), line, column);
    }

    GuideField line(RuleSet rules, int line, Column column) {
        String ending = column == Column.STATE ? ".state" : ".federal";
        return TestRules.guide(rules, facts(), entries())
                .get("job_costs." + (who.code(200, 20) + line) + ending);
    }

    /** The rules of 2026. Today no constant is confirmed, so no line with one could be ready. */
    record RealRules(Status status) implements RuleSet {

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
                                    status))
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
