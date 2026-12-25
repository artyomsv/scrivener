package docvault.service.ops;

import docvault.service.db.InstanceLock;
import docvault.service.db.InstanceLock.Answer;
import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.function.Supplier;

/**
 * Start check 6 (docs/spec/09, section 13). Only the instance with the lock works. The others wait
 * and are not ready, without an end. It asks the server again after each pause.
 */
@Singleton
public class InstanceGuard {

    static final Duration PAUSE = Duration.ofSeconds(5);

    private final Supplier<Answer> lock;
    private final Runnable dropVaults;
    private final Runnable release;
    private final Thread thread;

    private volatile boolean held;

    /** Null before the first question. */
    private Answer last;

    private boolean mustDrop;
    private volatile boolean closed;

    @Inject
    InstanceGuard(InstanceLock lock, Event<InstanceLockLost> lost) {
        this(lock::ask, () -> lost.fire(new InstanceLockLost()), lock::release);
    }

    InstanceGuard(Supplier<Answer> lock, Runnable dropVaults, Runnable release) {
        this.lock = lock;
        this.dropVaults = dropVaults;
        this.release = release;
        this.thread = Thread.ofPlatform().daemon().name("instance-lock").unstarted(this::repeat);
    }

    /**
     * True while this instance may work. Who opens a vault asks after the vault is in its list. So
     * a vault that opens during a break is either refused or dropped.
     */
    public boolean isHeld() {
        return held;
    }

    /** The first question comes before a port is open, so a lone instance is ready at once. */
    void start() {
        ask();
        thread.start();
    }

    /** After a break the vaults are dropped first. Only then can this instance be ready again. */
    synchronized void ask() {
        if (closed) {
            return;
        }
        Answer before = last;
        last = lock.get();
        if (held && last != Answer.HELD) {
            held = false;
            mustDrop = true;
            SafeLog.error(LogEvent.INSTANCE_LOCK_LOST, null, code(last));
        } else if (last != before) {
            writeChange(before);
        }
        if (mustDrop) {
            dropVaults.run();
            mustDrop = false;
        }
        held = last == Answer.HELD;
    }

    /** A lone instance gets the lock with its first question. That needs no line. */
    private void writeChange(Answer before) {
        if (last != Answer.HELD) {
            SafeLog.warn(LogEvent.INSTANCE_LOCK_WAITS, code(last));
        } else if (before != null) {
            SafeLog.info(LogEvent.INSTANCE_LOCK_TAKEN);
        }
    }

    private static CodeField code(Answer answer) {
        StartFault fault =
                answer == Answer.OTHER_INSTANCE
                        ? StartFault.SECOND_INSTANCE
                        : StartFault.DATABASE_REFUSED;
        return new CodeField(CodeField.Name.FAILURE_CODE, fault);
    }

    private void repeat() {
        while (!closed) {
            try {
                Thread.sleep(PAUSE);
                ask();
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException e) {
                // The vaults are not dropped yet. The next round tries it again.
                SafeLog.error(LogEvent.INSTANCE_LOCK_LOST, e);
            }
        }
    }

    /**
     * Frees the lock when all observers of the end of the service are ready. So the next instance
     * does not have to wait for the end of the process.
     */
    @PreDestroy
    synchronized void close() {
        closed = true;
        held = false;
        release.run();
    }
}
