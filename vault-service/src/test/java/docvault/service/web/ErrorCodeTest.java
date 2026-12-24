package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import org.junit.jupiter.api.Test;

/** ErrorStatusTest in arch compares the codes and their status with the specification. */
@Covers("NFR-68")
class ErrorCodeTest {

    @Test
    void theTextIsTheCodeOfTheAnswer() {
        assertEquals("not_found", ErrorCode.NOT_FOUND.toString());
        assertEquals("too_large", FieldCode.TOO_LARGE.toString());
    }

    /** "Retry-After" is on each 429 and on service_unavailable, and on no other code. */
    @Test
    void theCodesWithAWaitingTime() {
        for (ErrorCode code : ErrorCode.values()) {
            boolean expected = code.status() == 429 || code == ErrorCode.SERVICE_UNAVAILABLE;
            assertEquals(expected, code.usualWait().isPresent(), code::toString);
        }
    }
}
