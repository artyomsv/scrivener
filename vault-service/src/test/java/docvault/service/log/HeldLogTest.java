package docvault.service.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** The text that a test searches for a secret. LogLinesTest has the cases of late lines. */
class HeldLogTest {

    private static final String ENDED =
            "{\"event\":\"request_ended\",\"requestId\":\"TEST-request\"}\n";

    @Test
    void aLineThatIsNotJsonStaysInTheText() {
        HeldLog log = HeldLog.start();
        HeldLog.answered("TEST-request");
        write(log, "TEST-line of a library\n" + ENDED + "TEST-start");

        assertEquals("TEST-line of a library\n" + ENDED, log.afterTheRequests());
    }

    @Test
    void aTextWithoutARequestProvesNothing() {
        HeldLog.answered("TEST-request");
        HeldLog log = HeldLog.start();
        write(log, ENDED);

        assertThrows(AssertionError.class, log::afterTheRequests);
    }

    /** Everybody can read the report of a test. */
    @Test
    void theMessageOfAFaultDoesNotShowTheText() {
        HeldLog log = HeldLog.start();
        HeldLog.answered("TEST-other");
        write(log, "CANARY-secret\n" + ENDED);

        String message =
                assertThrows(AssertionError.class, () -> log.afterTheRequests(Duration.ZERO))
                        .getMessage();

        assertTrue(message.startsWith("1 of 1 requests"), "it says how many");
        assertFalse(message.contains("CANARY-"), "it shows no text");
    }

    private static void write(HeldLog log, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        log.write(bytes, 0, bytes.length);
    }
}
