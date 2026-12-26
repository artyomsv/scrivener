package docvault.pack.chzhtax.rules;

import docvault.pack.api.GuideField;
import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.Step;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.Formula.Result;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The form of 2026 with a made-up formula for each line. The real formulas come later. */
record TestRules(Status status, Function<FormLine, Result> results) implements RuleSet {

    static final String CONSTANT = "ch-zh-tax.1970.test";

    static final String SOURCE = "ch-zh-tax.src.test";

    private static final Rules2026 REAL = new Rules2026();

    /** Each line has a result from one constant that somebody confirmed. */
    static TestRules confirmed() {
        return new TestRules(Status.CONFIRMED, line -> result(constant()));
    }

    /** Nothing is calculated. */
    static RuleSet withoutFormulas() {
        return new TestRules(Status.CONFIRMED, line -> null);
    }

    static Result result(Operand... operands) {
        Step step = new Step("ch-zh-tax.step.test", "test", List.of(operands), TestYear.AMOUNT);
        return new Result(List.of(step), Optional.empty());
    }

    static Operand constant() {
        return operand(Optional.empty(), Optional.of(CONSTANT), Optional.empty());
    }

    static Operand value(UUID valueId) {
        return operand(Optional.of(valueId), Optional.empty(), Optional.empty());
    }

    static Operand reference(String refId) {
        return operand(Optional.empty(), Optional.empty(), Optional.of(refId));
    }

    private static Operand operand(
            Optional<UUID> valueId, Optional<String> constantId, Optional<String> refId) {
        return new Operand(
                valueId, constantId, refId, Optional.of(TestYear.AMOUNT), Optional.empty());
    }

    static Map<String, GuideField> guide(RuleSet rules, YearFacts facts, List<OwnEntry> entries) {
        return new GuideBuilder(rules, facts, entries)
                .sections().stream()
                        .flatMap(section -> section.fields().stream())
                        .collect(
                                Collectors.toMap(
                                        field -> field.id().replace("ch-zh-tax.line.", ""),
                                        Function.identity()));
    }

    @Override
    public List<RuleConstant> constants() {
        return List.of(
                new RuleConstant(
                        CONSTANT,
                        1970,
                        Column.BOTH,
                        new BigDecimal("0.01"),
                        Unit.CHF,
                        SOURCE,
                        "TEST-place",
                        LocalDate.EPOCH,
                        status));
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
    public OpenRules open() {
        return REAL.open();
    }

    @Override
    public List<AttachmentRule> attachments() {
        return REAL.attachments();
    }

    @Override
    public List<Formula> formulas() {
        return sections().stream()
                .flatMap(section -> section.lines().stream())
                .flatMap(line ->
                        Stream.ofNullable(results.apply(line))
                                .<Formula>map(result -> new TestFormula(line.id(), result)))
                .toList();
    }

    private record TestFormula(String lineId, Result found) implements Formula {

        @Override
        public Result result(
                YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
            return found;
        }
    }
}
