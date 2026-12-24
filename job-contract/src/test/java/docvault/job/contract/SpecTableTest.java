package docvault.job.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import java.util.List;

class SpecTableTest {

    private static final String TEXT =
            """
            ## TEST-one
            | Code | Text |
            |---|---|
            | `test_wrong` | - |

            ## TEST-two
            | Other |
            |---|
            | `test_wrong` |

            | Code | Text |
            |---|---|
            | `test_a`, `test_b` | TEST-a |
            | `test_c` | |

            | `test_wrong` | - |
            """;

    @Test
    void readsOnlyTheNamedTableOfTheNamedSection() {
        assertEquals(
                List.of(List.of("`test_a`, `test_b`", "TEST-a"), List.of("`test_c`", "")),
                SpecTable.rows(TEXT, "## TEST-two", "| Code |"));
    }

    @Test
    void aMissingTableIsAnError() {
        assertThrows(
                IllegalStateException.class,
                () -> SpecTable.rows(TEXT, "## TEST-three", "| Code |"));
        assertThrows(
                IllegalStateException.class,
                () -> SpecTable.rows(TEXT, "## TEST-two", "| Missing |"));
    }

    @Test
    void findsEachCode() {
        assertEquals(List.of("test_a", "test_b"), SpecTable.codes("`test_a`, or `test_b`"));
    }
}
