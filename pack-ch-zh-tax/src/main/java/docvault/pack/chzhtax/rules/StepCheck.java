package docvault.pack.chzhtax.rules;

import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Operand;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.Formula.Result;
import docvault.pack.chzhtax.rules.LineState.Reason;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Looks at each number of a calculation. So a formula cannot make a line ready by itself. */
final class StepCheck {

    /** A line to import has checked amounts too, and they go into the totals. */
    private static final Set<GuideFieldState> HAS_AMOUNT =
            Set.of(GuideFieldState.READY, GuideFieldState.IMPORT_IN_FORM);

    private final Map<UUID, ValueFact> values;
    private final Map<String, RuleConstant> constants;
    private final OwnAnswers answers;

    StepCheck(YearFacts facts, List<RuleConstant> constants, OwnAnswers answers) {
        this.values =
                facts.documents().stream()
                        .flatMap(document -> document.values().stream())
                        .collect(Collectors.toMap(ValueFact::valueId, Function.identity()));
        this.constants =
                constants.stream().collect(Collectors.toMap(RuleConstant::id, Function.identity()));
        this.answers = answers;
    }

    /**
     * A calculated value has no list of its inputs here, so the pack cannot know if a person
     * checked them. It counts as not checked.
     */
    static boolean areChecked(List<ValueFact> values) {
        return values.stream().allMatch(value -> value.state() == ValueState.CHECKED);
    }

    Set<Reason> reasons(Result result, Map<String, GuideField> lines) {
        Set<Reason> reasons = EnumSet.noneOf(Reason.class);
        result.doubt().ifPresent(note -> reasons.add(Reason.DOUBT));
        operands(result)
                .forEach(operand -> {
                    if (!operand.valueId().map(this::isChecked).orElse(true)) {
                        reasons.add(Reason.VALUE_NOT_CHECKED);
                    }
                    if (!operand.constantId().map(this::isConfirmed).orElse(true)) {
                        reasons.add(Reason.CONSTANT_PRELIMINARY);
                    }
                    operand.refId().flatMap(id -> reason(id, lines)).ifPresent(reasons::add);
                });
        return reasons;
    }

    private boolean isChecked(UUID valueId) {
        ValueFact value = values.get(valueId);
        return value != null && areChecked(List.of(value));
    }

    private boolean isConfirmed(String constantId) {
        RuleConstant constant = constants.get(constantId);
        return constant != null && constant.status() == Status.CONFIRMED;
    }

    private Optional<Reason> reason(String refId, Map<String, GuideField> lines) {
        if (refId.startsWith(OwnForms.PREFIX)) {
            return answers.isAnswered(refId.substring(OwnForms.PREFIX.length()))
                    ? Optional.empty()
                    : Optional.of(Reason.ANSWER_MISSING);
        }
        GuideField line = lines.get(refId);
        return line != null
                        && HAS_AMOUNT.contains(line.state())
                        && !(Fault.is("step_not_ready")
                                && line.state() == GuideFieldState.IMPORT_IN_FORM)
                ? Optional.empty()
                : Optional.of(Reason.LINE_NOT_READY);
    }

    /** The values of the papers, and those that only the calculation names. */
    List<ValueFact> values(List<ValueFact> papers, Optional<Result> result) {
        Stream<ValueFact> used =
                result.stream()
                        .flatMap(StepCheck::operands)
                        .flatMap(operand -> operand.valueId().stream())
                        .flatMap(id -> Stream.ofNullable(values.get(id)));
        return Stream.concat(papers.stream(), used).distinct().toList();
    }

    /** The sources of the constants in the order of the steps, then those of the rule. */
    List<String> sources(Optional<Formula> formula, Optional<Result> result) {
        Optional<Result> found = result.filter(known -> !known.steps().isEmpty());
        Stream<String> ofConstants =
                found.stream()
                        .flatMap(StepCheck::operands)
                        .flatMap(operand -> operand.constantId().stream())
                        .flatMap(id -> Stream.ofNullable(constants.get(id)))
                        .map(RuleConstant::sourceNeedId);
        Stream<String> ofRule =
                found.flatMap(known -> formula).stream().flatMap(rule -> rule.sources().stream());
        return Stream.concat(ofConstants, ofRule).distinct().toList();
    }

    private static Stream<Operand> operands(Result result) {
        return result.steps().stream().flatMap(step -> step.operands().stream());
    }
}
