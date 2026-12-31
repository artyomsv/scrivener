package docvault.service.document;

import docvault.arch.Covers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

/** Trial, never merge: all tests of the marks with the planted fault 10. */
@Covers({"FR-10", "FR-26", "FR-27"})
class MarkFault10TimeIgnoredTest extends MarkMovesTest {

    @BeforeEach
    void plant() {
        MarkMoves.fault = 10;
    }

    @AfterEach
    void heal() {
        MarkMoves.fault = 0;
    }
}
