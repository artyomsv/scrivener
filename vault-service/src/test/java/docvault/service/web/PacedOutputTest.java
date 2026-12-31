package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import io.vertx.core.Vertx;
import java.io.IOException;
import java.io.OutputStream;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.RepeatedTest;

/** Each kind of write waits for the thread of the connection (docs/spec/05, section 4). */
@Covers("NFR-24")
class PacedOutputTest {

    private static final int REPEATS = 100;

    private final Vertx vertx = Vertx.vertx();
    private final AtomicInteger taken = new AtomicInteger();

    @AfterEach
    void stopTheThreads() throws Exception {
        vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    @RepeatedTest(REPEATS)
    void aPartIsTakenWhenItsWriteEnds() throws Exception {
        assertEquals(3, takenAfter(answer -> answer.write(new byte[5], 1, 3)));
    }

    @RepeatedTest(REPEATS)
    void aWholeArrayIsTakenWhenItsWriteEnds() throws Exception {
        assertEquals(5, takenAfter(answer -> answer.write(new byte[5])));
    }

    @RepeatedTest(REPEATS)
    void aSingleByteIsTakenWhenItsWriteEnds() throws Exception {
        assertEquals(1, takenAfter(answer -> answer.write(7)));
    }

    private int takenAfter(Write write) throws Exception {
        return vertx.executeBlocking(() -> {
                    write.to(new PacedOutput(new LateAnswer()));
                    return taken.get();
                })
                .toCompletionStage()
                .toCompletableFuture()
                .get(10, TimeUnit.SECONDS);
    }

    private interface Write {
        void to(OutputStream answer) throws IOException;
    }

    /** As the stream of Quarkus: a write is only a task for the thread of the connection. */
    private final class LateAnswer extends OutputStream {

        @Override
        public void write(int value) {
            write(new byte[] {(byte) value}, 0, 1);
        }

        @Override
        public void write(byte[] bytes, int offset, int count) {
            Vertx.currentContext().runOnContext(ignored -> takeLate(count));
        }

        private void takeLate(int count) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            taken.addAndGet(count);
        }
    }
}
