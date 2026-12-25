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
import java.util.stream.Stream;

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
        List<PersonFact> adults = children.stream().filter(child -> isAdult(facts, child)).toList();
        OwnAnswers answers = new OwnAnswers(entries, List.of());
        Optional<Integer> inEducation = answers.text(ADULTS).map(Integer::valueOf);
        if (!adults.isEmpty() && inEducation.isEmpty()) {
            return ChildSteps.doubt(GuideNotes.ANSWER_MISSING);
        }
        int educated = inEducation.orElse(0);
        if (educated > adults.size()) {
            return ChildSteps.doubt(ChildNotes.ADULT_CHILDREN);
        }
        List<PersonFact> minors = children.stream().filter(child -> isMinor(facts, child)).toList();
        ChildUpkeep upkeep = ChildUpkeep.of(answers);
        // Without an education, nobody needs to say who pays for an adult child.
        boolean open =
                Stream.concat(
                                (Fault.is("minor_not_asked") ? List.<PersonFact>of() : minors)
                                        .stream(),
                                (educated > 0 && !Fault.is("adult_not_asked"))
                                                || Fault.is("asks_all_adults")
                                        ? adults.stream()
                                        : Stream.empty())
                        .anyMatch(child -> !upkeep.isAnswered(child.personId()));
        if (open && !Fault.is("open_child")) {
            return ChildSteps.doubt(GuideNotes.ANSWER_MISSING);
        }
        int paidAdults = paid(adults, upkeep);
        int counted =
                Fault.is("ignores_education")
                        ? paidAdults
                        : Fault.is("ignores_upkeep") ? educated : Math.min(educated, paidAdults);
        if (!Fault.is("which_adult")
                && counted > 0
                && educated < adults.size()
                && paidAdults < adults.size()) {
            return ChildSteps.doubt(UpkeepTexts.WHICH_ADULT);
        }
        return deduction(Fault.is("no_is_yes") ? minors.size() : paid(minors, upkeep), counted);
    }

    /** A child that was born after the tax year can be in the household already. */
    private boolean isMinor(YearFacts facts, PersonFact child) {
        return ChildSteps.age(facts, child)
                .filter(years ->
                        (years >= 0 || Fault.is("next_year"))
                                && years < age.value().intValueExact())
                .isPresent();
    }

    private boolean isAdult(YearFacts facts, PersonFact child) {
        return ChildSteps.age(facts, child)
                .filter(years -> years >= age.value().intValueExact())
                .isPresent();
    }

    private static int paid(List<PersonFact> children, ChildUpkeep upkeep) {
        return Math.toIntExact(
                children.stream().filter(child -> upkeep.isPaid(child.personId())).count());
    }

    private Result deduction(int minors, int adults) {
        if (minors + adults == 0) {
            return ChildSteps.nothing();
        }
        List<Operand> operands = new ArrayList<>();
        operands.add(ChildSteps.constant(age));
        operands.add(ChildSteps.ownCount(ChildUpkeep.ENTRY, minors));
        if (adults > 0) {
            operands.add(ChildSteps.ownCount(ADULTS, adults));
        }
        operands.add(ChildSteps.constant(amount));
        BigDecimal result = amount.value().multiply(BigDecimal.valueOf(minors + adults));
        return new Result(
                List.of(ChildSteps.step("child_deduction", operands, result)),
                Optional.empty(),
                Optional.of(UpkeepTexts.ADULT_MEANS)
                        .filter(note -> adults > 0 && !Fault.is("no_note")));
    }
}
