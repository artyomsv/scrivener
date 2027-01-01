package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The accounts, debts or insurances that one paper lists (docs/spec/07, section 9.1). The values of
 * one of them have one row, whatever fields it has. Without rows, the field with the most values
 * says how many there are.
 *
 * @param rows never empty, because a paper without a value must not get lost
 */
// holds content
record OverviewList(DocumentFact paper, List<List<ValueFact>> rows) {

    private static final String ACCOUNT = "account_last4";
    private static final String TAX = "withholding_tax";
    private static final String INTEREST = "interest_gross";

    private static final Map<String, List<String>> AMOUNTS =
            Map.of(
                    "bank_interest_statement", List.of("tax_value", INTEREST, TAX),
                    "debt_statement", List.of("debt", "interest"),
                    "life_insurance_value", List.of("tax_value"));

    /** One of them tells two entries apart. A debt has none: two debts can have one creditor. */
    private static final Set<String> NUMBERS = Set.of(ACCOUNT, "start_year", "end_year");

    OverviewList {
        rows = List.copyOf(rows);
    }

    static boolean isOf(String type) {
        return AMOUNTS.containsKey(type);
    }

    static OverviewList of(String type, DocumentFact paper) {
        List<ValueFact> values =
                paper.values().stream()
                        .filter(value ->
                                value.row().isPresent() || isOneOf(value, AMOUNTS.get(type)))
                        .toList();
        Map<List<Object>, List<ValueFact>> byRow =
                values.stream().collect(Collectors.groupingBy(value -> line(paper, value)));
        byRow.values()
                .removeIf(row ->
                        row.stream()
                                .noneMatch(value ->
                                        isOneOf(value, AMOUNTS.get(type))
                                                || isOneOf(value, List.of(ACCOUNT, "start_year"))));
        return new OverviewList(
                paper, byRow.isEmpty() ? List.of(List.of()) : List.copyOf(byRow.values()));
    }

    /** Without a row, the debt of one person and the interest of another are two debts. */
    private static List<Object> line(DocumentFact paper, ValueFact value) {
        return value.row().isPresent()
                ? List.of(value.row())
                : List.of(value.row(), paper.personId());
    }

    /** How many entries of the paper have no value for this amount. */
    int missing(String field) {
        int inRows =
                rows.stream()
                        .mapToInt(row -> Math.max(0, expected(row, field) - count(row, field)))
                        .sum();
        return field.equals(TAX) ? inRows : inRows + withoutAmount();
    }

    /** True if a person checked another number for each entry. */
    boolean isNumbered(String field) {
        List<ValueFact> numbers = Paper.values(paper, field);
        boolean isInRows = numbers.stream().anyMatch(number -> number.row().isPresent());
        return !field.equals("end_year")
                && StepCheck.areChecked(numbers)
                && different(numbers) >= size()
                && (!isInRows || rows.stream().allMatch(row -> count(row, field) >= entries(row)));
    }

    /**
     * For example the total beside its parts, or one account in two rows.
     *
     * @param amounts the amounts of one field in the sum, each above 0
     */
    boolean isTwice(List<ValueFact> amounts) {
        if (amounts.size() < 2 || NUMBERS.stream().anyMatch(this::isNumbered)) {
            return false;
        }
        List<ValueFact> accounts = Paper.values(paper, ACCOUNT);
        return different(accounts) < accounts.size() || hasTotal(amounts);
    }

    private static boolean hasTotal(List<ValueFact> amounts) {
        List<BigDecimal> francs =
                amounts.stream()
                        .flatMap(value -> value.money().stream())
                        .map(Money::amount)
                        .toList();
        BigDecimal sum = francs.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return francs.stream().anyMatch(one -> one.compareTo(sum.subtract(one)) == 0);
    }

    private int size() {
        return rows.stream().mapToInt(OverviewList::entries).sum();
    }

    /** For example two creditors without a row, and only one debt. */
    private int withoutAmount() {
        int found =
                paper.values().stream()
                        .filter(value -> isOneOf(value, List.of(ACCOUNT, "start_year")))
                        .filter(value ->
                                AMOUNTS.values().stream()
                                        .noneMatch(amounts -> isOneOf(value, amounts)))
                        .collect(
                                Collectors.groupingBy(
                                        ValueFact::fieldId,
                                        Collectors.mapping(
                                                OverviewList::entry, Collectors.toSet())))
                        .values()
                        .stream()
                        .mapToInt(Set::size)
                        .reduce(0, Math::max);
        return Math.max(0, found - size());
    }

    /** One number twice is one entry. Two equal fees are two, if they are not in one row. */
    private static Object entry(ValueFact value) {
        return value.type() == ValueType.MONEY
                ? value.row().<Object>map(row -> row).orElse(value.valueId())
                : SamePaper.text(value);
    }

    /** No tax is missing beside an interest of 0. */
    private static int expected(List<ValueFact> row, String field) {
        return field.equals(TAX)
                ? (int)
                        row.stream()
                                .filter(value -> Paper.isField(value, INTEREST))
                                .filter(ReturnFacts::isMoreThanZero)
                                .count()
                : entries(row);
    }

    private static int entries(List<ValueFact> row) {
        return AMOUNTS.values().stream()
                .flatMap(List::stream)
                .mapToInt(field -> count(row, field))
                .reduce(1, Math::max);
    }

    private static int count(List<ValueFact> row, String field) {
        return (int) row.stream().filter(value -> Paper.isField(value, field)).count();
    }

    private static int different(List<ValueFact> numbers) {
        return (int) numbers.stream().map(SamePaper::text).distinct().count();
    }

    private static boolean isOneOf(ValueFact value, Collection<String> fields) {
        return fields.stream().anyMatch(field -> Paper.isField(value, field));
    }

    @Override
    public String toString() {
        return "OverviewList[" + rows.size() + "]";
    }
}
