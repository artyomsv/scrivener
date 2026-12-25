package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.Optional;

/** Made-up values of one paper. Each is checked. Its ID comes from its field. */
final class TestValues {

    private TestValues() {}

    static Optional<Money> francs(String amount) {
        return Optional.of(new Money(new BigDecimal(amount), "CHF"));
    }

    static ValueFact money(String field, String amount) {
        return money(field, francs(amount).orElseThrow());
    }

    static ValueFact money(String field, Money amount) {
        return value(field, ValueType.MONEY, amount.amount().toPlainString(), Optional.of(amount));
    }

    static ValueFact text(String field, ValueType type, String text) {
        return value(field, type, text, Optional.empty());
    }

    private static ValueFact value(
            String field, ValueType type, String text, Optional<Money> money) {
        return new ValueFact(
                TestYear.id("TEST-" + field),
                "ch-zh-tax." + field,
                type,
                text,
                money,
                ValueState.CHECKED,
                Optional.empty(),
                Optional.empty());
    }

    static ValueFact unchecked(ValueFact value) {
        return new ValueFact(
                value.valueId(),
                value.fieldId(),
                value.type(),
                value.text(),
                value.money(),
                ValueState.UNCLEAR,
                value.personId(),
                value.row());
    }

    static ValueFact inRow(int row, ValueFact value) {
        return new ValueFact(
                TestYear.id(row + value.fieldId()),
                value.fieldId(),
                value.type(),
                value.text(),
                value.money(),
                value.state(),
                value.personId(),
                Optional.of(row));
    }
}
