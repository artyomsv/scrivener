package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.GuideField;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** A made-up return with papers of pillar 3a and the pension fund. All constants are confirmed. */
final class PensionCase {

    static final BigDecimal SMALL = limit("pillar3a_small");
    static final BigDecimal LARGE = limit("pillar3a_large");
    static final BigDecimal PURCHASE = limit("pillar3a_purchase");
    static final BigDecimal CENT = new BigDecimal("0.01");

    /** 20% of it is the large limit. */
    static final BigDecimal INCOME = LARGE.multiply(new BigDecimal("5"));

    private final TestYear year;
    private final List<OwnEntry> amounts = new ArrayList<>();
    private Optional<String> issuer = Optional.empty();
    private int papers;

    private PensionCase(TestYear year) {
        this.year = year;
    }

    /** Person 1 has a pension fund and an income. */
    static PensionCase single() {
        return new PensionCase(TestYear.single())
                .says("pension_fund_p1", "YES")
                .own("line_100", INCOME);
    }

    static PensionCase couple() {
        return new PensionCase(TestYear.couple())
                .says("pension_fund_p1", "YES")
                .says("pension_fund_p2", "YES")
                .own("line_100", INCOME)
                .own("line_101", INCOME);
    }

    PensionCase says(String entry, String text) {
        year.says(entry, text);
        return this;
    }

    PensionCase without(String entry) {
        year.without(entry);
        amounts.removeIf(known -> known.fieldId().equals(OwnForms.PREFIX + entry));
        return this;
    }

    PensionCase own(String entry, BigDecimal amount) {
        amounts.add(
                new OwnEntry(
                        OwnForms.PREFIX + entry,
                        Optional.of(new Money(amount, "CHF")),
                        Optional.empty(),
                        Optional.empty()));
        return this;
    }

    PensionCase ordinary(BigDecimal amount) {
        return paper(
                "pillar3a_certificate", TestYear.PRIMARY, Map.of("paid_ordinary", money(amount)));
    }

    PensionCase purchase(BigDecimal amount, String gap) {
        return paper(
                "pillar3a_certificate",
                TestYear.PRIMARY,
                Map.of("paid_purchase", money(amount), "purchase_for_year", gap));
    }

    PensionCase fundPurchase(BigDecimal amount) {
        return paper("pension_fund_purchase", TestYear.PRIMARY, Map.of("amount", money(amount)));
    }

    /** For all papers that follow. Without it, each paper has its own issuer. */
    PensionCase issuer(String name) {
        issuer = Optional.of(name);
        return this;
    }

    static String money(BigDecimal amount) {
        return "CHF " + amount.toPlainString();
    }

    /**
     * Adds a paper with checked values.
     *
     * @param values by the short ID of the field. A currency before the number makes it an amount
     */
    PensionCase paper(String type, UUID person, Map<String, String> values) {
        String name = "TEST-pension-" + papers++;
        year.document(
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
    PensionCase paper(TestPaper paper) {
        year.document(paper.build());
        return this;
    }

    private static ValueFact value(String paper, String field, String text) {
        Optional<Money> money =
                text.matches("[A-Z]{3} .*")
                        ? Optional.of(
                                new Money(new BigDecimal(text.substring(4)), text.substring(0, 3)))
                        : Optional.empty();
        return new ValueFact(
                TestYear.id(paper + field),
                "ch-zh-tax." + field,
                field.equals("purchase_for_year") ? ValueType.YEAR : ValueType.MONEY,
                text,
                money,
                ValueState.CHECKED,
                Optional.empty(),
                Optional.empty());
    }

    List<ValueFact> values() {
        return year.values();
    }

    /** The conditions of C15 for person 1, as if this were the return of a later year. */
    Optional<String> checkIn(int taxYear) {
        YearFacts known = year.facts();
        ReturnFacts later =
                new ReturnFacts(
                        new YearFacts(taxYear, known.persons(), known.documents()), entries());
        Map<String, Money> income = Map.of("ch-zh-tax.line.income.100", new Money(INCOME, "CHF"));
        return new Pillar3aPurchase(Who.ONE, later, income, PensionConstants.of(Constants2026.ALL))
                .check(new Steps());
    }

    GuideField line(String id) {
        return line(id, year.facts());
    }

    GuideField lineWithout(String id, ValueFact checked) {
        return line(id, year.unchecked(checked.valueId()));
    }

    /** With the constants as they are. */
    GuideField preliminary(String id) {
        return TestRules.guide(new Rules2026(), year.facts(), entries()).get(id);
    }

    private GuideField line(String id, YearFacts facts) {
        return TestRules.guide(new Confirmed(), facts, entries()).get(id);
    }

    private List<OwnEntry> entries() {
        List<OwnEntry> all = new ArrayList<>(year.entries());
        all.addAll(amounts);
        return all;
    }

    private static BigDecimal limit(String shortId) {
        return Constants2026.ALL.stream()
                .filter(constant -> constant.id().equals("ch-zh-tax.2026." + shortId))
                .findFirst()
                .orElseThrow()
                .value();
    }

    /** The rules of 2026, as if somebody had confirmed each constant. */
    private static final class Confirmed implements RuleSet {

        private static final Rules2026 REAL = new Rules2026();

        @Override
        public List<RuleConstant> constants() {
            return REAL.constants().stream()
                    .map(known ->
                            new RuleConstant(
                                    known.id(),
                                    known.year(),
                                    known.column(),
                                    known.value(),
                                    known.unit(),
                                    known.sourceNeedId(),
                                    known.sourcePlace(),
                                    known.readOn(),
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
            return PensionFormulas.of(constants());
        }
    }
}
