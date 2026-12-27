package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

@Covers("FR-20")
class TimedBodyTest {

    private final AtomicLong now = new AtomicLong(5);

    private final TimedBody body =
            new TimedBody(new ByteArrayInputStream(new byte[] {1, 2, 3, 4}), now::get);

    @Test
    void theBodyIsReadUntilTheEndOfItsTime() throws IOException {
        now.addAndGet(TimedBody.MOST.toNanos() - 1);
        assertEquals(1, body.read());
        assertEquals(2, body.read(new byte[2]));

        now.incrementAndGet();

        assertThrows(IOException.class, body::read);
        assertThrows(IOException.class, () -> body.read(new byte[2]));
    }
}
