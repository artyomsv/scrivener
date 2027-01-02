package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.SlowDownload;
import docvault.service.job.UsedMemory;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/**
 * T-PER-06 for a part of 1 GB: the service holds a fixed amount of it, whatever the browser does
 * (docs/spec/05, section 18.3). The part has the largest file (L11) 20 times, so the memory of the
 * test holds it only once.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-09", "NFR-24"})
class ExportPartMemoryTest extends PartWork {

    private static final int LARGEST = 50_000_000;
    private static final int TIMES = 20;

    /** What the service reads for a browser that takes nothing. */
    private static final long AHEAD = 8L * 1024 * 1024;

    private static final long GROWTH = 32_000_000;

    /** In the middle of each file, when all buffers of the way are in use. */
    private static final long LOOK = LARGEST / 2;

    private final AtomicLong read = new AtomicLong();

    @Test
    void aPartOfOneGigabyteHoldsLittle() throws Exception {
        UUID export = planned(Collections.nCopies(TIMES, large(LARGEST)).toArray(Ids[]::new));
        UsedMemory memory = new UsedMemory();
        storage.memory.reading = content -> counted(content, memory);

        try (SlowDownload part = new SlowDownload(browser, TestExports.pathOf(export, 1))) {
            SlowDownload.waitUntilTheWriterWaits();
            assertTrue(read.get() <= AHEAD, () -> "read " + read.get());

            long taken = part.drained();

            assertTrue(taken > (long) LARGEST * TIMES, () -> "only " + taken + " bytes came");
        }

        assertEquals(1, keys.all());
        assertTrue(memory.most() > 0, "nobody looked at the memory");
        assertTrue(memory.most() < GROWTH, () -> "held " + memory.most());
        System.out.println("ExportPartMemoryTest: held " + memory.most() + " bytes");
    }

    private InputStream counted(InputStream content, UsedMemory memory) {
        return new FilterInputStream(content) {

            private long given;

            @Override
            public int read(byte[] target, int offset, int count) throws IOException {
                int got = super.read(target, offset, count);
                read.addAndGet(Math.max(got, 0));
                if (given < LOOK && given + got >= LOOK) {
                    memory.look();
                }
                given += Math.max(got, 0);
                return got;
            }
        };
    }
}
