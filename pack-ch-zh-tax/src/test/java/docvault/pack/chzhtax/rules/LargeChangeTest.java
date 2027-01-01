package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.Finding;
import docvault.pack.api.Money;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.ZurichTaxPack;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** T-AGT-07: large changes with the exact limits of L57 (docs/spec/07, section 9.3). */
@Covers("FR-66")
class LargeChangeTest {

    private static final BigDecimal CENT = new BigDecimal("0.01");

    private static final BigDecimal LARGE_FRANCS = BigDecimal.valueOf(FindingRules.LARGE_FRANCS);

    private static final BigDecimal LARGE_PERCENT = BigDecimal.valueOf(FindingRules.LARGE_PERCENT);

    /** From this sum on, the percent are the higher limit. */
    private static final BigDecimal BOTH_LIMITS =
            LARGE_FRANCS
                    .multiply(new BigDecimal("100"))
                    .divide(LARGE_PERCENT, 2, RoundingMode.UNNECESSARY);

    private static final List<String> CHANGED = List.of("change_income_work");

    private static final List<String> ONE_YEAR = List.of("new_or_gone_income_work");

    @Test
    void theLimitsAreThoseOfTheSpecification() {
        assertEquals("500", LARGE_FRANCS.toPlainString());
        assertEquals("20", LARGE_PERCENT.toPlainString());
    }

    /** The old sum is so low that the percent are always enough. */
    @Test
    void theFrancsMustBeAboveTheirLimit() {
        for (BigDecimal old : List.of(CENT, LARGE_FRANCS)) {
            assertEquals(List.of(), changes(old, old.add(LARGE_FRANCS).subtract(CENT)));
            assertEquals(List.of(), changes(old, old.add(LARGE_FRANCS)));
            assertEquals(CHANGED, changes(old, old.add(LARGE_FRANCS).add(CENT)));
        }
    }

    /** The old sum is so high that the francs are always enough. */
    @Test
    void thePercentMustBeAboveTheirLimit() {
        BigDecimal old = BOTH_LIMITS.add(BOTH_LIMITS);
        BigDecimal limit = LARGE_FRANCS.add(LARGE_FRANCS);
        for (BigDecimal sign : List.of(BigDecimal.ONE, BigDecimal.ONE.negate())) {
            assertEquals(List.of(), changes(old, old.add(sign.multiply(limit.subtract(CENT)))));
            assertEquals(List.of(), changes(old, old.add(sign.multiply(limit))));
            assertEquals(CHANGED, changes(old, old.add(sign.multiply(limit.add(CENT)))));
        }
    }

    @Test
    void whereBothLimitsMeetNeitherIsReached() {
        assertEquals(List.of(), changes(BOTH_LIMITS, BOTH_LIMITS.add(LARGE_FRANCS)));
        assertEquals(CHANGED, changes(BOTH_LIMITS, BOTH_LIMITS.add(LARGE_FRANCS).add(CENT)));
        assertEquals(
                CHANGED, changes(BOTH_LIMITS, BOTH_LIMITS.subtract(LARGE_FRANCS).subtract(CENT)));
    }

    /** No percent of 0 can be calculated. */
    @Test
    void afterAnOldSumOf0OnlyTheFrancsCount() {
        assertEquals(List.of(), changes(BigDecimal.ZERO, LARGE_FRANCS));
        assertEquals(CHANGED, changes(BigDecimal.ZERO, LARGE_FRANCS.add(CENT)));
        assertEquals(CHANGED, changes(LARGE_FRANCS.add(CENT), BigDecimal.ZERO));
    }

    @Test
    void aSectionInOnlyOneYearCountsAboveTheFrancs() {
        for (BigDecimal low : List.of(CENT, LARGE_FRANCS.subtract(CENT), LARGE_FRANCS)) {
            assertEquals(List.of(), kinds(year(2026, salary(low), debt()), year(2025, debt())));
            assertEquals(List.of(), kinds(year(2026, debt()), year(2025, salary(low), debt())));
        }
        DocumentFact high = salary(LARGE_FRANCS.add(CENT));
        assertEquals(ONE_YEAR, kinds(year(2026, high, debt()), year(2025, debt())));
        assertEquals(ONE_YEAR, kinds(year(2026, debt()), year(2025, high, debt())));
    }

    @Test
    void withoutAYearBeforeThereIsNoChange() {
        YearFacts facts = year(2026, salary(BOTH_LIMITS));

        assertEquals(List.of(), changes(new ZurichTaxPack().findings(facts, Optional.empty())));
        assertEquals(List.of(), kinds(facts, year(2025)));
        assertEquals(List.of(), kinds(year(2026), year(2025, salary(BOTH_LIMITS))));
    }

    /** Else each sum of this year would be "new". */
    @Test
    void aYearWithOnlyItsTaxReturnIsNotCompared() {
        DocumentFact filed =
                new TestPaper("filed", "filed_return", TestYear.PRIMARY)
                        .francs("total_income", "0.01")
                        .build();

        assertEquals(List.of(), kinds(year(2026, salary(BOTH_LIMITS)), year(2025, filed)));
    }

    @Test
    void aSumThatNobodyCheckedGivesNoChange() {
        DocumentFact high = salary(BOTH_LIMITS);
        DocumentFact low = salary(CENT);
        DocumentFact open = OverviewPapers.unchecked(paper("open", CENT));

        assertEquals(CHANGED, kinds(year(2026, high), year(2025, low)));
        assertEquals(List.of(), kinds(year(2026, OverviewPapers.unchecked(high)), year(2025, low)));
        assertEquals(List.of(), kinds(year(2026, high), year(2025, OverviewPapers.unchecked(low))));
        // One open value is enough: the sum is not the sum of the year yet.
        assertEquals(List.of(), kinds(year(2026, high, open), year(2025, low)));
        assertEquals(List.of(), kinds(year(2026, high), year(2025, low, open)));
        // It is also not "gone" while its value waits.
        assertEquals(List.of(), kinds(year(2026, open, debt()), year(2025, high, debt())));
    }

    @Test
    void aChangeNamesTheValuesAndPapersOfBothYears() {
        DocumentFact old = paper("old", CENT);
        DocumentFact now = paper("now", BOTH_LIMITS);
        YearFacts facts = year(2026, now, debt());
        Finding found = found(facts, year(2025, old, debt())).getFirst();

        assertEquals("LARGE_CHANGE", found.kind());
        assertEquals("ch-zh-tax.find.change_income_work", found.id());
        assertEquals(List.of(old.documentId(), now.documentId()), found.documentIds());
        assertEquals(
                Stream.of(old, now)
                        .flatMap(paper -> paper.values().stream())
                        .map(ValueFact::valueId)
                        .toList(),
                found.valueIds());
    }

    /** The user need not open the papers of both years to see what the question is about. */
    @Test
    void theTextSaysWhichYearHasTheHigherSum() {
        DocumentFact low = paper("low", CENT);
        DocumentFact high = paper("high", BOTH_LIMITS);

        assertEquals("higher_income_work", text(year(2026, high), year(2025, low)));
        assertEquals("lower_income_work", text(year(2026, low), year(2025, high)));
        assertEquals("new_income_work", text(year(2026, high, debt()), year(2025, debt())));
        assertEquals("gone_income_work", text(year(2026, debt()), year(2025, high, debt())));
    }

    private static String text(YearFacts now, YearFacts old) {
        List<Finding> found = found(now, old);
        assertEquals(1, found.size());
        return found.getFirst().textKey().substring(FindingRules.PREFIX.length());
    }

    /** It is in the net salary already, so the section has nothing in the year before. */
    @Test
    void anAllowanceThatCameWithTheSalaryIsNoSumOfItsYear() {
        assertEquals(
                List.of("new_or_gone_income_allowances"),
                kinds(
                        year(2026, allowance("true"), debt()),
                        year(2025, allowance("false"), debt())));
    }

    private static DocumentFact allowance(String paidDirectly) {
        return new TestPaper("allowance", "family_allowance", TestYear.PRIMARY)
                .money("amount", new Money(BOTH_LIMITS, "CHF"))
                .word("paid_directly", ValueType.YES_NO, paidDirectly)
                .build();
    }

    private static List<String> changes(BigDecimal old, BigDecimal now) {
        return kinds(year(2026, paper("now", now)), year(2025, paper("old", old)));
    }

    private static List<String> kinds(YearFacts now, YearFacts old) {
        return changes(found(now, old));
    }

    private static List<String> changes(List<Finding> found) {
        return found.stream()
                .filter(finding -> finding.kind().equals("LARGE_CHANGE"))
                .map(finding -> finding.id().substring(FindingRules.PREFIX.length()))
                .toList();
    }

    /** Only the changes: each of these years misses some papers too. */
    private static List<Finding> found(YearFacts now, YearFacts old) {
        List<Finding> all = new ZurichTaxPack().findings(now, Optional.of(old));
        assertTrue(all.stream().anyMatch(finding -> finding.kind().equals("MISSING_PAPER")));
        return all.stream().filter(finding -> finding.kind().equals("LARGE_CHANGE")).toList();
    }

    private static YearFacts year(int year, DocumentFact... papers) {
        return new YearFacts(year, TestYear.single().facts().persons(), List.of(papers));
    }

    private static DocumentFact salary(BigDecimal amount) {
        return paper("salary", amount);
    }

    private static DocumentFact paper(String name, BigDecimal amount) {
        return new TestPaper(name, "salary_certificate", TestYear.PRIMARY)
                .money("net_salary", new Money(amount, "CHF"))
                .build();
    }

    /** The same in both years, so both have a sum and no change. */
    private static DocumentFact debt() {
        return new TestPaper("debt", "debt_statement", TestYear.PRIMARY)
                .francs("debt", "0.01")
                .francs("interest", "0.00")
                .build();
    }
}
