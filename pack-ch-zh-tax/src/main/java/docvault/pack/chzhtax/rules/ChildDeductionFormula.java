package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.PersonFact;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Rule C30 of docs/spec/07, section 11: the deduction for the children of the household.
 *
 * @param age a child that completed this year of its life is an adult
 * @param amount for one child
 */
record ChildDeductionFormula(String lineId, RuleConstant age, RuleConstant amount)
        implements Formula {

    private static final String ADULTS = "adult_children_in_education";

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        List<PersonFact> children = ChildSteps.children(facts);
        if (children.stream().anyMatch(child -> child.birthYear().isEmpty())) {
            return ChildSteps.doubt(ChildNotes.BIRTH_YEAR);
        }
        int limit = age.value().intValueExact();
        List<Integer> ages =
                children.stream().flatMap(child -> ChildSteps.age(facts, child).stream()).toList();
        // A child that was born after the tax year can be in the household already.
        long minors = ages.stream().filter(years -> years >= 0 && years < limit).count();
        long adults = ages.stream().filter(years -> years >= limit).count();
        Optional<Long> inEducation =
                new OwnAnswers(entries, List.of()).text(ADULTS).map(Long::parseLong);
        if (adults > 0 && inEducation.isEmpty()) {
            return ChildSteps.doubt(GuideNotes.ANSWER_MISSING);
        }
        if (inEducation.orElse(0L) > adults) {
            return ChildSteps.doubt(ChildNotes.ADULT_CHILDREN);
        }
        long counted = minors + inEducation.orElse(0L);
        if (counted == 0) {
            return ChildSteps.nothing();
        }
        List<Operand> operands = new ArrayList<>();
        operands.add(ChildSteps.constant(age));
        operands.add(ChildSteps.count(minors));
        inEducation.ifPresent(number -> operands.add(ChildSteps.ownCount(ADULTS, number)));
        operands.add(ChildSteps.constant(amount));
        BigDecimal result = amount.value().multiply(BigDecimal.valueOf(counted));
        return new Result(
                List.of(ChildSteps.step("child_deduction", operands, result)), Optional.empty());
    }
}
