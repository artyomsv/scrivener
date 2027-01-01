package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * One made-up value, and how a paper of such values looks for the pack.
 *
 * @param person whose value it is
 * @param isNamed the name is at the value. Else only the paper says whose it is
 * @param row 0 for a value without a row
 * @param cents only for an amount, else -1
 * @param state {@code UNCLEAR} is a value that nobody could read
 */
record OverviewLine(
        UUID person,
        boolean isNamed,
        int row,
        String field,
        int cents,
        String text,
        ValueState state) {

    boolean isAmount() {
        return cents >= 0;
    }

    boolean isChecked() {
        return state == ValueState.CHECKED;
    }

    OverviewLine in(ValueState other) {
        return new OverviewLine(
                person, isNamed, row, field, cents, other == ValueState.UNCLEAR ? "" : text, other);
    }

    private ValueFact fact(UUID valueId) {
        boolean isMoney = isAmount() && state != ValueState.UNCLEAR;
        return new ValueFact(
                valueId,
                "ch-zh-tax." + field,
                isAmount() ? ValueType.MONEY : ValueType.TEXT,
                text,
                isMoney ? Optional.of(francs(cents)) : Optional.empty(),
                state,
                isNamed ? Optional.of(person) : Optional.empty(),
                row == 0 ? Optional.empty() : Optional.of(row));
    }

    static Money francs(int cents) {
        return new Money(BigDecimal.valueOf(cents, 2), "CHF");
    }

    static DocumentFact paper(int number, String type, UUID holder, List<OverviewLine> lines) {
        return new DocumentFact(
                new UUID(number, 0),
                "ch-zh-tax." + type,
                Optional.of(holder),
                Optional.of("TEST payer"),
                true,
                IntStream.range(0, lines.size())
                        .mapToObj(place -> lines.get(place).fact(new UUID(number, place + 1L)))
                        .toList());
    }
}
