package docvault.service.ops;

import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.storage.DeleteList;
import docvault.service.storage.ObjectStore;
import docvault.service.storage.ObjectStoreException;
import docvault.service.storage.Storage;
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

    private final Supplier<ObjectStore> files;
    private final Supplier<DeleteList> deleteList;
    private final Thread thread;

    /** The fault of the last question. Before the first one nobody knows S3. */
    private volatile Optional<StoreFault> fault = Optional.of(StoreFault.UNREACHABLE);

    private boolean isAway;
    private volatile boolean closed;

    /** The start checks open the storage later, so each question asks for it. */
    @Inject
    StorageWatch(Storage storage) {
        this(storage::files, storage::deleteList);
    }

    StorageWatch(Supplier<ObjectStore> files, Supplier<DeleteList> deleteList) {
        this.files = files;
        this.deleteList = deleteList;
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

    /**
     * The two questions need the address, the certificate, the key and both buckets. Without the
     * bucket "control" no deletion can end.
     */
    private Optional<StoreFault> answer() {
        try {
            files.get().list(Optional.empty(), 1);
            deleteList.get().check();
            return Optional.empty();
        } catch (ObjectStoreException e) {
            return Optional.of(e.fault());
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
