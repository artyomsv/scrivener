package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** A made-up paper that holds only the values that a test names, each one checked at first. */
final class TestPaper {

    private final String name;
    private final String type;
    private final UUID person;
    private String issuer;
    private boolean issuerChecked = true;
    private Optional<Integer> row = Optional.empty();
    private ValueState state = ValueState.CHECKED;
    private final List<ValueFact> values = new ArrayList<>();

    /**
     * The name makes the IDs and the issuer, so two papers of a test need two names.
     *
     * @param person null for a paper that names nobody
     */
    TestPaper(String name, String type, UUID person) {
        this.name = "TEST-" + name;
        this.type = "ch-zh-tax." + type;
        this.person = person;
        this.issuer = this.name + "-issuer";
    }

    /** An empty text is a paper that names no issuer. */
    TestPaper issuer(String other) {
        issuer = other;
        return this;
    }

    /** Nobody checked the name of the issuer. */
    TestPaper uncheckedIssuer() {
        issuerChecked = false;
        return this;
    }

    /** The next values are from this line of the paper. */
    TestPaper row(int other) {
        row = Optional.of(other);
        return this;
    }

    /** Nobody checked the next values. */
    TestPaper unchecked() {
        state = ValueState.MACHINE;
        return this;
    }

    TestPaper francs(String field, String amount) {
        return money(field, amount, Optional.of(new Money(new BigDecimal(amount), "CHF")), null);
    }

    /** An amount that the paper has for another person. */
    TestPaper francs(String field, String amount, UUID of) {
        return money(field, amount, Optional.of(new Money(new BigDecimal(amount), "CHF")), of);
    }

    TestPaper money(String field, Money money) {
        return money(field, money.amount().toPlainString(), Optional.of(money), null);
    }

    TestPaper unreadable(String field) {
        return money(field, "TEST-text", Optional.empty(), null);
    }

    TestPaper word(String field, ValueType type, String text) {
        return value(field, type, text, Optional.empty(), null);
    }

    private TestPaper money(String field, String text, Optional<Money> money, UUID of) {
        return value(field, ValueType.MONEY, text, money, of);
    }

    private TestPaper value(
            String field, ValueType valueType, String text, Optional<Money> money, UUID of) {
        values.add(
                new ValueFact(
                        TestYear.id(name + "-" + values.size()),
                        "ch-zh-tax." + field,
                        valueType,
                        text,
                        money,
                        state,
                        Optional.ofNullable(of),
                        row));
        return this;
    }

    DocumentFact build() {
        return new DocumentFact(
                TestYear.id(name),
                type,
                Optional.ofNullable(person),
                Optional.of(issuer).filter(known -> !known.isEmpty()),
                issuerChecked,
                values);
    }
}
