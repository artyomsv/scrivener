package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Rule C17, line 616: the limit of a couple or of one person, with children and others. */
record PremiumLimitSum(String lineId, String couple, String single, Extra children, Extra supported)
        implements Formula {

    /**
     * An additional amount.
     *
     * @param deductions the deductions that give a right to it
     */
    record Extra(String line, List<String> deductions) {

        /** For example an own amount for a child that the household does not have. */
        boolean isForgotten(Map<String, Money> lines) {
            return !lines.containsKey(line)
                    && deductions.stream()
                            .flatMap(deduction -> Stream.ofNullable(lines.get(deduction)))
                            .anyMatch(amount -> amount.amount().signum() != 0);
        }
    }

    @Override
    public Set<String> parts(YearFacts facts) {
        return Stream.of(
                        amounts(facts).stream(),
                        children.deductions().stream().filter(line -> !Fault.is("child_part")),
                        supported.deductions().stream())
                .flatMap(lines -> lines)
                .collect(Collectors.toSet());
    }

    /** The lines of the sum. The deductions are not in it, they only decide about the extras. */
    private Set<String> amounts(YearFacts facts) {
        return Set.of(base(facts), children.line(), supported.line());
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        String base = base(facts);
        if (!otherLines.containsKey(base)) {
            return new Result(List.of(), Optional.empty());
        }
        if (children.isForgotten(otherLines)) {
            return new Result(List.of(), Optional.of(PremiumTexts.CHILDREN));
        }
        if (supported.isForgotten(otherLines)) {
            return new Result(List.of(), Optional.of(PremiumTexts.SUPPORTED));
        }
        if (!LineSum.areUsable(amounts(facts), otherLines)) {
            return new Result(List.of(), Optional.of(PensionTexts.AMOUNT_UNUSABLE));
        }
        List<Operand> operands = LineSum.operands(amounts(facts), otherLines);
        Steps steps = new Steps();
        steps.round(steps.sum(operands));
        return new Result(steps.all(), Optional.empty());
    }

    private String base(YearFacts facts) {
        return PremiumLimit.isCouple(facts) ? couple : single;
    }
}
