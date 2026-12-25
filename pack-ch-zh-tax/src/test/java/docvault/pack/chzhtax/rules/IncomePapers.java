package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Money;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/** Made-up papers for the rules C01 to C03, and what the tests of these rules ask. */
final class IncomePapers {

    static final List<UUID> ADULTS = List.of(TestYear.PRIMARY, TestYear.PARTNER);

    /** The lines of person 1. Those of person 2 have the next code. */
    static final List<Integer> CODES = List.of(100, 102, 140, 142);

    private IncomePapers() {}

    static TestYear papers(int code, UUID person, String... amounts) {
        TestYear year = TestYear.couple();
        for (int index = 0; index < amounts.length; index++) {
            year.document(paper("P" + index, code, person, amounts[index]).build());
        }
        return year;
    }

    static TestYear sideJob(UUID person, String sourceTax) {
        return TestYear.couple()
                .document(paper("1", 102, person, "0.01").francs("source_tax", sourceTax).build());
    }

    static TestPaper paper(String name, int code, UUID person, String amount) {
        return empty(name, code, person).francs(code < 140 ? "net_salary" : "amount", amount);
    }

    /** All that the line needs but the amount. */
    static TestPaper empty(String name, int code, UUID person) {
        return switch (code) {
            case 100 -> salary(name, person, "false");
            case 102 -> salary(name, person, "true");
            case 140 -> daily(name, person, "UNEMPLOYMENT", "true");
            default -> familyAllowance(name, person, "true");
        };
    }

    static TestPaper salary(String name, UUID person, String sideJob) {
        return new TestPaper(name, "salary_certificate", person)
                .word("side_job", ValueType.YES_NO, sideJob);
    }

    static TestPaper allowance(
            String name, UUID person, String kind, String paidDirectly, String amount) {
        return daily(name, person, kind, paidDirectly).francs("amount", amount);
    }

    static TestPaper daily(String name, UUID person, String kind, String paidDirectly) {
        return new TestPaper(name, "daily_allowance", person)
                .word("kind", ValueType.TEXT, kind)
                .word("paid_directly", ValueType.YES_NO, paidDirectly);
    }

    static TestPaper familyAllowance(String name, UUID person, String paidDirectly) {
        return new TestPaper(name, "family_allowance", person)
                .word("paid_directly", ValueType.YES_NO, paidDirectly);
    }

    static List<UUID> amountIds(TestYear year) {
        return year.values().stream()
                .filter(value -> value.type() == ValueType.MONEY)
                .map(ValueFact::valueId)
                .sorted()
                .toList();
    }

    static void assertMissing(GuideField line) {
        assertEquals(GuideFieldState.NEEDS_CHECK, line.state(), line.id());
        assertEquals(Optional.of(GuideNotes.ANSWER_MISSING), line.noteKey(), line.id());
        assertEquals(Optional.empty(), line.amount(), line.id());
    }

    /** All other lines of the rules C01 to C03 are empty. */
    static void assertOnlyIn(Map<String, GuideField> guide, int code) {
        CODES.stream()
                .flatMap(first -> Stream.of(first, first + 1))
                .forEach(other -> {
                    boolean empty = guide.get("income." + other).state() == GuideFieldState.EMPTY;
                    if (other == code) {
                        assertFalse(empty, "income." + other);
                    } else {
                        assertTrue(empty, "income." + other);
                    }
                });
    }

    static Optional<Money> francs(String amount) {
        return Optional.of(new Money(new BigDecimal(amount), "CHF"));
    }

    static Map<String, GuideField> guide(TestYear year) {
        return TestRules.guide(new Rules2026(), year.facts(), year.entries());
    }
}
