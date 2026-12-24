package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** T-GTW-09: the outputs of a job stay in L37 (200 MB) and L43 (numbers 1 to 41). */
class OutputBudgetTest {

    private static final long ALL = 200_000_000;

    private final OutputBudget budget = new OutputBudget();

    @Test
    void onlyTheNumbersOfTheSpecificationExist() {
        assertFalse(budget.take(0, 0));
        assertTrue(budget.take(1, 0));
        assertTrue(budget.take(41, 0));
        assertFalse(budget.take(42, 0));
    }

    @Test
    void theSumOfAllPartsIsLimited() {
        assertTrue(budget.take(1, ALL - 1));
        assertFalse(budget.take(2, 2));
        assertTrue(budget.take(2, 1));
        assertFalse(budget.take(3, 1));
    }

    @Test
    void onePartIsLimitedToo() {
        assertFalse(budget.take(1, ALL + 1));
        assertFalse(budget.take(1, Long.MAX_VALUE));
        assertTrue(budget.take(1, ALL));
    }

    /** The sandbox repeats a part after a lost connection. */
    @Test
    void aRepeatedPartCountsOnceWithItsLargestSize() {
        assertTrue(budget.take(1, ALL - 10));
        assertTrue(budget.take(1, ALL - 10));
        assertTrue(budget.take(1, 1));
        assertFalse(budget.take(2, 11));
        assertTrue(budget.take(2, 10));
    }
}
