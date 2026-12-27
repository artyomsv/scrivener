package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import org.junit.jupiter.api.Test;

@Covers("FR-20")
class UserStreamsTest {

    private final UserStreams streams = new UserStreams(2);

    @Test
    void theThirdStreamWaitsForTheEndOfAnother() {
        assertTrue(streams.start("TEST-a"));
        assertTrue(streams.start("TEST-a"));
        assertFalse(streams.start("TEST-a"));

        streams.end("TEST-a");

        assertTrue(streams.start("TEST-a"));
        assertFalse(streams.start("TEST-a"));
    }

    @Test
    void eachUserHasOwnPlacesAndLeavesNothing() {
        streams.start("TEST-a");
        streams.start("TEST-a");
        assertTrue(streams.start("TEST-b"));
        assertEquals(2, streams.users());

        streams.end("TEST-b");
        streams.end("TEST-a");
        streams.end("TEST-a");

        assertEquals(0, streams.users());
    }
}
