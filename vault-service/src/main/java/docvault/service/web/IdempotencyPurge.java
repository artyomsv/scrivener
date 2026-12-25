package docvault.service.web;

import docvault.service.db.Sql;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.ops.InstanceGuard;
import docvault.service.web.dao.IdempotencyDao;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

/**
 * Deletes the keys of old create requests (docs/spec/README.md, section 10.4). It works at the
 * start and then once a day, and only in the instance with the lock.
 */
@Singleton
public class IdempotencyPurge {

    /** The most rows of one transaction, so no request waits long for it. */
    static final int PART = 500;

    static final Duration DAY = Duration.ofDays(1);
    static final Duration PAUSE_AFTER_A_FAULT = Duration.ofHours(1);
    static final Duration PAUSE_WITHOUT_THE_LOCK = Duration.ofMinutes(1);

    private final IntSupplier part;
    private final BooleanSupplier mayWork;
    private final Thread thread;

    private volatile boolean closed;

    @Inject
    IdempotencyPurge(Sql sql, IdempotencyDao keys, InstanceGuard instance) {
        this(() -> sql.asWorker(tx -> keys.deleteExpired(tx, PART)), instance::isHeld);
    }

    /**
     * @param part deletes one part and gives the number of its rows
     */
    IdempotencyPurge(IntSupplier part, BooleanSupplier mayWork) {
        this.part = part;
        this.mayWork = mayWork;
        this.thread =
                Thread.ofPlatform().daemon().name("idempotency-purge").unstarted(this::repeat);
    }

    /** Scheduled work is off in the tests of Quarkus (docs/spec/10, section 2). */
    void start(@Observes StartupEvent event) {
        if (LaunchMode.current() != LaunchMode.TEST) {
            thread.start();
        }
    }

    private void repeat() {
        while (!closed) {
            try {
                Thread.sleep(round());
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** Works once, and gives the time until the next round. */
    Duration round() {
        if (!mayWork.getAsBoolean()) {
            return PAUSE_WITHOUT_THE_LOCK;
        }
        try {
            purge();
            return DAY;
        } catch (RuntimeException e) {
            if (!closed) {
                SafeLog.error(LogEvent.IDEMPOTENCY_PURGE_FAILED, e);
            }
            return PAUSE_AFTER_A_FAULT;
        }
    }

    /** Each part is one transaction. */
    private void purge() {
        int deleted = PART;
        while (deleted == PART && !closed) {
            deleted = part.getAsInt();
        }
    }

    @PreDestroy
    void close() {
        closed = true;
    }
}
