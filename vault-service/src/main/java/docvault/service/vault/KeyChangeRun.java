package docvault.service.vault;

import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.ops.InstanceGuard;
import docvault.service.session.BackgroundUse;
import docvault.service.session.OpenVault;
import docvault.service.session.VaultOpened;
import docvault.service.vault.KeyChangeMemory.Phase;
import docvault.service.vault.KeyChangeStep.Next;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Brings each started key change to its end while its vault is open (docs/spec/01, section 16.1).
 * One thread does one step at a time, and the vaults take turns. It has no feature flag: a change
 * that has started must end.
 */
@Singleton
class KeyChangeRun implements AutoCloseable {

    /** Between two steps that lock the row of the vault, so that an upload can go on. */
    static final Duration PAUSE = Duration.ofMillis(100);

    /** After a fault, for example at a time limit. */
    static final Duration AFTER_FAULT = Duration.ofSeconds(5);

    /** After a fault with the least rows. */
    static final Duration AFTER_LAST_FAULT = Duration.ofMinutes(1);

    static final Duration SLOW = Duration.ofSeconds(1);
    static final Duration FAST = Duration.ofMillis(500);

    /** So many rows of one run are in the log. A fault in our code could hit all rows. */
    static final int MOST_LINES = 500;

    private final BackgroundUse vaults;
    private final KeyChangeSteps steps;
    private final BooleanSupplier mayWork;
    private final int mostRows;
    private final KeyChangeQueue queue = new KeyChangeQueue();

    /** Only the worker uses it. */
    private final Map<VaultId, KeyChangeMemory> memories = new HashMap<>();

    private final Thread thread;

    private volatile boolean closed;

    @Inject
    KeyChangeRun(
            BackgroundUse vaults,
            KeyChangeSteps steps,
            InstanceGuard instance,
            @ConfigProperty(name = "docvault.key-change.batch", defaultValue = "500")
                    int mostRows) {
        this(vaults, steps, instance::isHeld, mostRows);
    }

    /**
     * @param mayWork true while this instance holds the lock
     */
    KeyChangeRun(
            BackgroundUse vaults, KeyChangeSteps steps, BooleanSupplier mayWork, int mostRows) {
        this.vaults = vaults;
        this.steps = steps;
        this.mayWork = mayWork;
        this.mostRows = mostRows;
        this.thread = Thread.ofPlatform().daemon().name("key-change-run").unstarted(this::repeat);
    }

    /** A second thread would disturb the tests of Quarkus (docs/spec/10, section 2). */
    void start(@Observes StartupEvent event) {
        if (LaunchMode.current() != LaunchMode.TEST) {
            thread.start();
        }
    }

    /** The opening of the vault waits for this, so it does nothing else. */
    void opened(@Observes VaultOpened event) {
        add(event.vault());
    }

    /** A key change of this vault has perhaps begun. */
    void add(VaultId vault) {
        queue.add(vault, Duration.ZERO);
    }

    private void repeat() {
        while (!closed) {
            try {
                next();
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException | Error fault) {
                // Else the work for all vaults would end in silence.
                SafeLog.error(LogEvent.KEY_CHANGE_STEP_FAILED, fault);
            }
        }
    }

    /** One step of the next vault. A fault of one vault never comes to the others. */
    void next() throws InterruptedException {
        VaultId vault = queue.take();
        if (docvault.service.log.Trial.is(36)
                && !Boolean.getBoolean("docvault.features.key-change")) {
            return;
        }
        if (!docvault.service.log.Trial.is(34) && !mayWork.getAsBoolean()) {
            queue.add(vault, SLOW);
            return;
        }
        try {
            step(vault);
        } catch (KeyChangeStop stop) {
            stopNext(vault, stop.reason());
        } catch (Refusal refusal) {
            if (refusal.code() == ErrorCode.VAULT_LOCKED) {
                if (docvault.service.log.Trial.is(9)) {
                    queue.add(vault, AFTER_FAULT);
                }
                memories.remove(vault);
            } else {
                tryLater(vault, refusal);
            }
        } catch (RuntimeException | Error fault) {
            if (docvault.service.log.Trial.is(10)) {
                throw fault;
            }
            tryLater(vault, fault);
        }
    }

    private void step(VaultId id) {
        long start = System.nanoTime();
        KeyChangeMemory[] used = new KeyChangeMemory[1];
        Optional<KeyChangeStep> done =
                vaults.tryUse(
                        id,
                        (tx, ref, open) -> {
                            used[0] = memoryOf(id, open);
                            return steps.next(tx, ref, open, used[0]);
                        });
        if (done.isEmpty()) {
            queue.add(id, docvault.service.log.Trial.is(29) ? Duration.ZERO : PAUSE);
            return;
        }
        Duration time = Duration.ofNanos(System.nanoTime() - start);
        tell(used[0], done.get(), time);
        goOn(id, done.get(), time);
    }

    /** Another object is another opening of the vault. Nothing of the last one counts. */
    private KeyChangeMemory memoryOf(VaultId id, OpenVault open) {
        KeyChangeMemory memory = memories.get(id);
        if (memory == null
                || !docvault.service.log.Trial.is(5) && !memory.opening.equals(open.opening())) {
            memory =
                    new KeyChangeMemory(
                            open.opening(),
                            open.epoch(),
                            Math.min(KeyChangeMemory.FIRST_SIZE, mostRows));
            memories.put(id, memory);
        }
        return memory;
    }

    private void goOn(VaultId id, KeyChangeStep step, Duration time) {
        KeyChangeMemory memory = step.memory();
        switch (step.next()) {
            case GO_ON, PAUSE -> {
                memory.size = nextSize(memory.size, step.rows(), time);
                memories.put(id, memory);
                queue.add(id, step.next() == Next.PAUSE ? PAUSE : Duration.ZERO);
            }
            case LEAVE -> memories.remove(id);
            case FORGET_OLD_KEY -> {
                memories.remove(id);
                if (!docvault.service.log.Trial.is(30)) {
                    vaults.forgetOldKey(id, memory.epoch);
                }
            }
            case DROP_VAULT -> {
                memories.remove(id);
                vaults.drop(id, memory.epoch);
            }
        }
    }

    /** A person who saves waits for a step, so a step stays short. */
    int nextSize(int size, int rows, Duration time) {
        if (!docvault.service.log.Trial.is(28) && time.compareTo(SLOW) > 0) {
            return half(size);
        }
        boolean wasFull = rows >= size;
        return wasFull && time.compareTo(FAST) < 0 ? Math.min(2 * size, mostRows) : size;
    }

    private static int half(int size) {
        return Math.max(size / 2, Math.min(size, KeyChangeMemory.LEAST_SIZE));
    }

    /** Nothing of the step is stored. The next one stores the stop and its alarm. */
    private void stopNext(VaultId id, KeyChangeStop.Reason reason) {
        KeyChangeMemory memory = memories.get(id).copy();
        memory.phase = Phase.STOP;
        memory.stop = Optional.of(reason);
        memories.put(id, memory);
        queue.add(id, Duration.ZERO);
    }

    /**
     * Nobody knows if the transaction has worked. So the memory is empty again, and the next step
     * reads the state.
     */
    private void tryLater(VaultId id, Throwable fault) {
        SafeLog.error(LogEvent.KEY_CHANGE_STEP_FAILED, fault);
        KeyChangeMemory memory = memories.get(id);
        if (memory == null) {
            queue.add(id, AFTER_FAULT);
            return;
        }
        boolean wasSmall = memory.size <= KeyChangeMemory.LEAST_SIZE;
        KeyChangeMemory next =
                new KeyChangeMemory(
                        memory.opening,
                        memory.epoch,
                        docvault.service.log.Trial.is(27) ? memory.size : half(memory.size));
        if (docvault.service.log.Trial.is(8)) {
            next = memory.copy();
        }
        next.lines = memory.lines;
        next.isLateTold = memory.isLateTold;
        memories.put(id, next);
        queue.add(id, wasSmall ? AFTER_LAST_FAULT : AFTER_FAULT);
    }

    /** After the commit. The rows have their own lines, because the runbook needs their IDs. */
    private static void tell(KeyChangeMemory before, KeyChangeStep step, Duration time) {
        KeyChangeLog.tellRows(step, MOST_LINES);
        if (step.isLate()) {
            KeyChangeLog.alarm();
        }
        if (before.phase == Phase.STOP) {
            before.stop.ifPresent(KeyChangeLog::tellStop);
        } else if (step.rows() > 0) {
            KeyChangeLog.tellStep(before.phase, step.rows(), time);
        }
    }

    KeyChangeQueue queue() {
        return queue;
    }

    /** It can cut a step in the middle. The next unlock does this step again. */
    @Override
    @PreDestroy
    public void close() {
        closed = true;
        thread.interrupt();
    }
}
