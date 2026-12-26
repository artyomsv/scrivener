package docvault.service.session;

import docvault.service.db.Sql;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.ops.InstanceGuard;
import docvault.service.session.dao.VaultSessionSweepDao;
import docvault.service.vault.VaultId;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Deletes ended sessions and old unlock checks, and drops each open vault without a valid session
 * (docs/spec/README.md, section 10.4). It is the second line behind the timer of each open vault.
 * It works only in the instance with the lock.
 */
@Singleton
public class SessionSweep {

    static final Duration PAUSE = Duration.ofSeconds(30);

    /** The failed ones count for L08, which looks back a shorter time than this. */
    private static final Duration CHECKS_KEPT = Duration.ofMinutes(20);

    private final Sql sql;
    private final VaultSessionSweepDao rows;
    private final VaultLock lock;
    private final OpenVaults vaults;
    private final InstanceGuard instance;
    private final Thread thread;

    private volatile boolean closed;

    @Inject
    SessionSweep(
            Sql sql,
            VaultSessionSweepDao rows,
            VaultLock lock,
            OpenVaults vaults,
            InstanceGuard instance) {
        this.sql = sql;
        this.rows = rows;
        this.lock = lock;
        this.vaults = vaults;
        this.instance = instance;
        this.thread = Thread.ofPlatform().daemon().name("session-sweep").unstarted(this::repeat);
    }

    /** Scheduled work is off in the tests of Quarkus (docs/spec/10, section 2). */
    void start(@Observes StartupEvent event) {
        if (LaunchMode.current() != LaunchMode.TEST) {
            thread.start();
        }
    }

    private void repeat() {
        while (!closed) {
            if (instance.isHeld()) {
                round();
            }
            try {
                Thread.sleep(PAUSE);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** Works once. A fault of one step does not stop the others. */
    void round() {
        attempt(this::endTimedOut);
        attempt(() -> sql.asWorker(tx -> rows.deleteOldChecks(tx, CHECKS_KEPT)));
        attempt(this::dropVaultsWithoutSession);
    }

    /** The worker role finds the users, but only a user can write into the own access log. */
    private void endTimedOut() {
        List<String> users = sql.asWorker(rows::usersWithEnded);
        for (String sub : users) {
            attempt(() -> lock.endTimedOut(new SessionOwner(sub)));
        }
    }

    private void dropVaultsWithoutSession() {
        // First the list: the row of a vault is always older than its place in the list.
        Set<VaultId> unused = new HashSet<>(vaults.openNow());
        if (!unused.isEmpty()) {
            sql.asWorker(rows::vaultsInUse).forEach(unused::remove);
            unused.forEach(vaults::dropWithoutSession);
        }
    }

    private void attempt(Runnable step) {
        try {
            step.run();
        } catch (RuntimeException e) {
            if (!closed) {
                SafeLog.error(LogEvent.SESSION_END_FAILED, e);
            }
        }
    }

    @PreDestroy
    void close() {
        closed = true;
    }
}
