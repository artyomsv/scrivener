package docvault.service.content;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.Step;
import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import docvault.service.document.DocumentId;
import docvault.service.document.Place;
import docvault.service.document.ValueSetContentV1;
import docvault.service.document.ValueSetContentV1.NewerReading;
import docvault.service.document.ValueSetContentV1.Origin;
import docvault.service.document.ValueSetContentV1.Reading;
import docvault.service.document.ValueSetContentV1.Value;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/** The content of the sample value_set/v1.bin: a checked, a calculated and a dismissed value. */
public final class TestValueSet {

    private static final Optional<Money> CENT = Optional.of(money("0.01"));
    private static final Optional<Place> PLACE = Optional.of(place(1, "0.1", "0.2", "0.3", "0.25"));

    private static final Value CHECKED =
            new Value(
                    id(5),
                    "TEST-pack.field.a",
                    ValueType.MONEY,
                    "0.01",
                    CENT,
                    Optional.of("TEST-0.01"),
                    PLACE,
                    Optional.of(id(7)),
                    Optional.of(1),
                    ValueState.CHECKED,
                    Origin.EXTRACT,
                    Optional.of(90),
                    true,
                    false,
                    Optional.of(
                            new Reading(
                                    "0.00",
                                    Optional.of(money("0.00")),
                                    Optional.of("TEST-0.OO"),
                                    PLACE)),
                    Optional.of(
                            new NewerReading(
                                    "0.02",
                                    Optional.of(money("0.02")),
                                    Optional.of("TEST-0.02"),
                                    Optional.of(place(2, "0", "0", "1", "1")),
                                    Instant.EPOCH)),
                    Optional.empty(),
                    Optional.of(Instant.EPOCH),
                    Optional.of("TEST-sub"));

    private static final Value CALCULATED =
            new Value(
                    id(6),
                    "TEST-pack.field.b",
                    ValueType.MONEY,
                    "0.01",
                    CENT,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    ValueState.CALCULATED,
                    Origin.CALCULATION,
                    Optional.empty(),
                    false,
                    false,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(step())),
                    Optional.empty(),
                    Optional.empty());

    private static final Value DISMISSED =
            new Value(
                    id(8),
                    "TEST-pack.field.c",
                    ValueType.TEXT,
                    "TEST-Ä",
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    ValueState.UNCLEAR,
                    Origin.STATEMENT_IMPORT,
                    Optional.of(0),
                    false,
                    true,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty());

    public static final ValueSetContentV1 CONTENT =
            new ValueSetContentV1(
                    id(9),
                    "TEST-pack",
                    "TEST-version",
                    Optional.of("TEST-instructions"),
                    Optional.of("TEST-model"),
                    Optional.of(id(4)),
                    List.of(CHECKED, CALCULATED, DISMISSED));

    /** The next version, in which only the calculated value is left. */
    public static final ValueSetContentV1 NEXT =
            new ValueSetContentV1(
                    id(9),
                    "TEST-pack",
                    "TEST-version",
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    List.of(CALCULATED));

    private TestValueSet() {}

    /** The same values for another document. */
    public static ValueSetContentV1 of(DocumentId document, ValueSetContentV1 content) {
        return new ValueSetContentV1(
                document.value(),
                content.packId(),
                content.packVersion(),
                content.instructionsVersion(),
                content.modelName(),
                content.jobId(),
                content.values());
    }

    private static Step step() {
        Operand value =
                new Operand(
                        Optional.of(id(5)),
                        Optional.empty(),
                        Optional.empty(),
                        CENT,
                        Optional.empty());
        Operand constant =
                new Operand(
                        Optional.empty(),
                        Optional.of("TEST-pack.constant.a"),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(BigDecimal.ONE));
        return new Step("TEST-pack.step.a", "SUM", List.of(value, constant), money("0.01"));
    }

    private static Money money(String amount) {
        return new Money(new BigDecimal(amount), "CHF");
    }

    private static Place place(int page, String... box) {
        return new Place(page, Stream.of(box).map(BigDecimal::new).toList());
    }

    private static UUID id(int number) {
        return TestContents.id(number);
    }
}
