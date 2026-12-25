package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ListRow;
import docvault.pack.api.Money;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.Paper.Choice;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * A row for each amount of a paper. A paper without an amount has one row too, so nobody misses it.
 *
 * @param amounts the fields with an amount
 * @param less the fields that go off. If there is one, the paper has only one row
 * @param date the field with the date, if the paper has one
 * @param choices they decide if the paper is in the list
 */
record PaperRows(
        String type,
        List<String> amounts,
        List<String> less,
        Optional<String> date,
        List<Choice> choices)
        implements RowSource {

    private static final String CURRENCY = "CHF";

    static PaperRows each(String type, String... amounts) {
        return new PaperRows(type, List.of(amounts), List.of(), Optional.empty(), List.of());
    }

    PaperRows less(String field) {
        return new PaperRows(type, amounts, List.of(field), date, choices);
    }

    PaperRows dated(String field) {
        return new PaperRows(type, amounts, less, Optional.of(field), choices);
    }

    PaperRows only(Choice choice) {
        return new PaperRows(type, amounts, less, date, List.of(choice));
    }

    @Override
    public List<ListRow> rows(YearFacts facts, UsedLines guide) {
        return facts.documents().stream()
                .filter(document -> document.documentTypeId().equals("ch-zh-tax." + type))
                .filter(document -> matches(document).noneMatch(Match.NO::equals))
                .flatMap(this::rows)
                .toList();
    }

    private Stream<Match> matches(DocumentFact document) {
        return choices.stream().map(choice -> choice.match(document));
    }

    private Stream<ListRow> rows(DocumentFact document) {
        List<ValueFact> found = values(document, amounts);
        List<ValueFact> off = values(document, less);
        return found.isEmpty() || !less.isEmpty()
                ? Stream.of(row(document, found, off))
                : found.stream().map(value -> row(document, List.of(value), off));
    }

    private ListRow row(DocumentFact document, List<ValueFact> found, List<ValueFact> off) {
        List<ValueFact> dates = dates(document, found);
        // Without the part that others paid, the whole amount would look like the own cost.
        boolean missing =
                found.isEmpty() || (!Fault.is("row_amount") && !less.isEmpty() && off.isEmpty());
        Optional<BigDecimal> total = missing ? Optional.empty() : sum(found);
        Optional<BigDecimal> amount = total.flatMap(sum -> sum(off).map(sum::subtract));
        List<ValueFact> values =
                Stream.of(
                                found.stream(),
                                off.stream(),
                                dates.stream(),
                                choices.stream()
                                        .flatMap(choice -> choice.values(document).stream()))
                        .flatMap(all -> all)
                        .toList();
        boolean open =
                matches(document).anyMatch(Match.OPEN::equals)
                        || amount.filter(sum -> sum.signum() >= 0).isEmpty();
        return new ListRow(
                dates.stream().findFirst().flatMap(PaperRows::day),
                document.issuer(),
                Optional.empty(),
                amount.map(sum -> new Money(sum, CURRENCY)),
                Optional.of(document.documentId()),
                values.stream().map(ValueFact::valueId).toList(),
                open || !StepCheck.areChecked(values));
    }

    private static List<ValueFact> values(DocumentFact document, List<String> fields) {
        return fields.stream().flatMap(field -> Paper.values(document, field).stream()).toList();
    }

    /** The date of the same line of the paper, else the one of the whole paper. Never a guess. */
    private List<ValueFact> dates(DocumentFact document, List<ValueFact> found) {
        List<ValueFact> all = values(document, date.stream().toList());
        Optional<Integer> line = found.stream().findFirst().flatMap(ValueFact::row);
        List<ValueFact> same = all.stream().filter(value -> value.row().equals(line)).toList();
        List<ValueFact> fit =
                same.isEmpty()
                        ? all.stream().filter(value -> value.row().isEmpty()).toList()
                        : same;
        return fit.size() == 1 ? fit : List.of();
    }

    /** Empty if one amount is not there in francs. The pack changes no currency. */
    private static Optional<BigDecimal> sum(List<ValueFact> values) {
        List<BigDecimal> francs =
                values.stream()
                        .flatMap(value -> value.money().stream())
                        .filter(money -> money.currency().equals(CURRENCY))
                        .map(Money::amount)
                        .toList();
        return francs.size() == values.size()
                ? Optional.of(francs.stream().reduce(BigDecimal.ZERO, BigDecimal::add))
                : Optional.empty();
    }

    private static Optional<LocalDate> day(ValueFact value) {
        try {
            return Optional.of(LocalDate.parse(value.text()));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }
}
