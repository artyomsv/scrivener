package docvault.service.ops;

import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.storage.OwnBuckets;
import docvault.service.storage.StoreFault;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Asks S3 again and again if it answers (docs/spec/09, section 14.3). The ready path only reads the
 * last answer, so it never waits for S3. The service runs on without S3 and is not ready.
 */
@Singleton
public class StorageWatch {

    static final Duration PAUSE = Duration.ofSeconds(10);

    /**
     * Shorter, so one lost answer is over before the cluster has asked the ready path three times.
     */
    static final Duration PAUSE_AFTER_A_FAULT = Duration.ofSeconds(5);

    private final Supplier<Optional<StoreFault>> question;
    private final Thread thread;

    /** The fault of the last question. Before the first one nobody knows S3. */
    private volatile Optional<StoreFault> fault = Optional.of(StoreFault.UNREACHABLE);

    private boolean isAway;
    private volatile boolean closed;

    /** It asks for the marker of both buckets. Without "control" no deletion can end. */
    @Inject
    StorageWatch(OwnBuckets buckets) {
        this(buckets::ask);
    }

    /**
     * @param question gives the fault of S3 or of a bucket, or nothing
     */
    StorageWatch(Supplier<Optional<StoreFault>> question) {
        this.question = question;
        this.thread = Thread.ofPlatform().daemon().name("storage-watch").unstarted(this::repeat);
    }

    boolean isThere() {
        return fault.isEmpty();
    }

    /**
     * After the start checks. The first question comes before a port is open, so a service with a
     * good storage is ready at once.
     */
    void start(@Observes @Priority(2) StartupEvent event) {
        ask();
        thread.start();
    }

    /** The log has one line for each change, not for each question. */
    void ask() {
        Optional<StoreFault> now = answer();
        if (closed) {
            // The service stops, so the answer says nothing about S3.
            return;
        }
        Optional<StoreFault> before = fault;
        fault = now;
        if (fault.isPresent() && !(isAway && fault.equals(before))) {
            isAway = true;
            SafeLog.warn(
                    LogEvent.STORAGE_AWAY, new CodeField(CodeField.Name.FAILURE_CODE, fault.get()));
        } else if (fault.isEmpty() && isAway) {
            isAway = false;
            SafeLog.info(LogEvent.STORAGE_BACK);
        }
    }

    /** A fault of the database must not end the thread. The next question can have an answer. */
    private Optional<StoreFault> answer() {
        try {
            return question.get();
        } catch (RuntimeException e) {
            return Optional.of(StoreFault.OTHER);
        }
    }

    Duration pause() {
        return isThere() ? PAUSE : PAUSE_AFTER_A_FAULT;
    }

    private void repeat() {
        while (!closed) {
            try {
                Thread.sleep(pause());
            } catch (InterruptedException e) {
                return;
            }
            if (!closed) {
                ask();
            }
        }
    }

    /** Before the client of S3 is closed: a question after that would find no storage. */
    void close(@Observes ShutdownEvent event) {
        close();
    }

    void close() {
        closed = true;
    }
}
