package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import docvault.arch.Covers;
import java.time.Instant;
import org.junit.jupiter.api.Test;

@Covers({"FR-01", "NFR-11"})
class LoginMarkTest {

    /** Calculated with another program. A new way to make it needs a new text of its use. */
    @Test
    void itIsTheStartOfAHash() {
        assertEquals("WmHYOu6OyfGgAHUq1XMVtA", mark("TEST-user", "TEST-sid"));
    }

    @Test
    void anotherLoginAndAnotherPersonHaveAnotherOne() {
        String mark = mark("TEST-user", "TEST-sid");

        assertNotEquals(mark, mark("TEST-user", "TEST-sid-2"));
        assertNotEquals(mark, mark("TEST-user-2", "TEST-sid"));
        assertNotEquals(mark("TEST-a", "TEST-bc"), mark("TEST-aTEST-b", "c"));
    }

    /** A fresh login has a new time, but it is the same login. */
    @Test
    void onlyThePersonAndTheLoginCount() {
        Login later =
                new Login("TEST-user", "TEST-sid", Instant.ofEpochSecond(1), true, "TEST", "TEST");

        assertEquals(mark("TEST-user", "TEST-sid"), LoginMark.of(later));
    }

    private static String mark(String sub, String sid) {
        return LoginMark.of(new Login(sub, sid, Instant.EPOCH, false, null, null));
    }
}
