package docvault.service.session;

import docvault.crypto.KeyBytes;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.log.AlarmKind;
import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.ops.InstanceGuard;
import docvault.service.ops.InstanceLockLost;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.runtime.ShutdownEvent;
import jakarta.enterprise.event.Event;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * The open vaults in memory, and the only way to use one (docs/spec/01, section 11). Each use asks
 * the database first, so a deleted session row stops the next use at once. A use that has passed
 * this check may end its transaction, also when its session ends in the meantime. The key is
 * overwritten after it.
 */
@Singleton
public class OpenVaults {

    /** The next look at a vault whose key is changing now. */
    private static final Duration SOON = Duration.ofSeconds(1);

    private final Sql sql;
    private final SessionCheck sessions;
    private final VaultHooks hooks;
    private final VaultPlaces places;

    /** True from the end of the service on. */
    private volatile boolean ended;

    @Inject
    OpenVaults(
            Sql sql,
            SessionCheck sessions,
            InstanceGuard instance,
            Event<VaultOpened> opened,
            Event<VaultClosed> closed,
            @ConfigProperty(name = "docvault.index.max-open-vaults", defaultValue = "8") int most) {
        this(
                sql,
                sessions,
                new VaultHooks(
                        instance::isHeld,
                        id -> opened.fire(new VaultOpened(id)),
                        id -> closed.fire(new VaultClosed(id)),
                        VaultHooks::runLater),
                most);
    }

    OpenVaults(Sql sql, SessionCheck sessions, VaultHooks hooks, int most) {
        this.sql = sql;
        this.sessions = sessions;
        this.hooks = hooks;
        this.places = new VaultPlaces(most);
    }

    /** The vaults that are open now. One that opens or closes at this moment is not there. */
    public Set<VaultId> openNow() {
        return places.ids();
    }

    /**
     * True when the vault of this session is in memory. It is no proof for a use, which asks the
     * database again and waits for the end of a key change.
     */
    boolean isOpen(StoredSession session) {
        return session.hasKeyOfItsVault() && places.isOpen(session.vault(), session.epoch());
    }

    /**
     * True when the key in memory for this epoch is not this one. Then somebody has changed the
     * database. A vault that is not in memory proves nothing, so the answer is false. It never
     * waits.
     */
    public boolean hasOtherKey(VaultRef ref, KeyBytes vaultKey) {
        return places.find(ref.id())
                .filter(vault -> vault.epoch() == ref.epoch())
                .filter(vault -> places.hasOtherKey(vault, vaultKey))
                .isPresent();
    }

    /** Background work. Any valid session of the vault permits it. */
    public <T> T withVault(VaultId id, VaultWork<T> work) {
        return use(
                listed(id),
                (tx, ref, vault) -> {
                    requireAnySession(tx, ref, vault);
                    return work.in(tx, ref, vault);
                });
    }

    /** Work for a request. Only the session of this request permits it. */
    public <T> T withVault(VaultId id, SessionName session, VaultWork<T> work) {
        return use(
                listed(id),
                (tx, ref, vault) -> {
                    if (!sessions.isValid(tx, ref, session)) {
                        // The vault stays open for the other sessions of its user.
                        requireAnySession(tx, ref, vault);
                        throw locked();
                    }
                    return work.in(tx, ref, vault);
                });
    }

    /**
     * Puts a vault into memory. The caller has tested the keys, is in no transaction, and closes
     * its own ones.
     *
     * @param sub the user of the vault
     * @param startSession writes the session row in an own transaction, or does nothing when there
     *     is one. It runs only when there is a place. If this method fails after it, the caller
     *     deletes the row
     */
    void open(VaultRef ref, String sub, VaultKeys keys, Runnable startSession) {
        OpenVault vault = new OpenVault(ref, sub, keys);
        boolean placed = false;
        boolean listed = false;
        // The end of this vault waits until all observers know that it is open.
        vault.startUse();
        try {
            places.waitForKeyChange(vault.id());
            dropOlder(vault);
            placed = places.take(vault);
            startSession.run();
            if (placed) {
                sql.asKnownUser(vault, tx -> timeLeft(tx, vault));
                places.list(vault, () -> !ended && hooks.mayOpen().getAsBoolean());
                listed = true;
                // A lock that came before the vault was in the list did not find it there.
                check(vault);
                tellOpened(vault);
            }
        } finally {
            vault.endUse();
            if (!listed) {
                vault.overwriteKey();
            }
            if (placed && !listed) {
                places.free(vault.id());
            }
        }
    }

    KeyExchange exchangeOf(VaultId id) {
        return new KeyExchange(this, places, sessions, id);
    }

    private void dropOlder(OpenVault vault) {
        places.find(vault.id()).filter(old -> old.epoch() < vault.epoch()).ifPresent(this::drop);
    }

    private void tellOpened(OpenVault vault) {
        try {
            hooks.opened().accept(vault.id());
        } catch (RuntimeException e) {
            drop(vault);
            throw e;
        }
    }

    OpenVault listed(VaultId id) {
        return find(id).orElseThrow(OpenVaults::locked);
    }

    Optional<OpenVault> find(VaultId id) {
        return places.find(id);
    }

    /**
     * The lock comes before the transaction, so a waiting use holds no connection. The second look
     * into the list is under this lock: a drop either is seen here or waits for this use.
     */
    private <T> T use(OpenVault vault, VaultWork<T> work) {
        vault.startUse();
        try {
            if (places.holds(vault)) {
                return inUse(vault, work);
            }
        } finally {
            vault.endUse();
        }
        // After a key change the same vault is in the list as a new object.
        return use(listed(vault.id()), work);
    }

    <T> T inUse(OpenVault vault, VaultWork<T> work) {
        if (!places.holds(vault)) {
            throw locked();
        }
        return sql.asKnownUser(vault, tx -> work.in(tx, currentOrDrop(tx, vault), vault));
    }

    private VaultRef currentOrDrop(Tx tx, OpenVault vault) {
        return sessions.current(tx, vault)
                .orElseThrow(() -> {
                    tellWrongEpoch(tx, vault);
                    drop(vault);
                    return locked();
                });
    }

    /** A key change ends in the memory before the next use. So somebody changed the database. */
    private void tellWrongEpoch(Tx tx, OpenVault vault) {
        if (sessions.hasOtherEpoch(tx, vault)) {
            SafeLog.warn(
                    LogEvent.SECURITY_ALARM,
                    new CodeField(CodeField.Name.FAILURE_CODE, AlarmKind.VAULT_EPOCH_WRONG));
        }
    }

    void requireAnySession(Tx tx, VaultRef ref, OpenVault vault) {
        if (sessions.timeLeft(tx, ref).isEmpty()) {
            drop(vault);
            throw locked();
        }
    }

    private Duration timeLeft(Tx tx, OpenVault vault) {
        return sessions.current(tx, vault)
                .flatMap(ref -> sessions.timeLeft(tx, ref))
                .orElseThrow(OpenVaults::locked);
    }

    /** A session can last longer by then, so the timer asks again and does not trust its time. */
    private void checkLater(OpenVault vault, Duration left) {
        hooks.later().accept(left, () -> check(vault));
    }

    void check(OpenVault vault) {
        timeLeftOrDrop(vault).ifPresent(left -> checkLater(vault, left));
    }

    /** After the end of a session. The vault stays open for the other sessions of its user. */
    void dropWithoutSession(VaultId id) {
        places.find(id).ifPresent(this::timeLeftOrDrop);
    }

    /** Without a clear answer the key goes too. The next request with a session opens it again. */
    Optional<Duration> timeLeftOrDrop(OpenVault vault) {
        // A lock must not wait behind another lock, which waits for the end of running work.
        if (!vault.tryToStartUse()) {
            // Either the vault has left the list, or a KeyExchange looks at it again at its end.
            return places.holds(vault) ? Optional.of(SOON) : Optional.empty();
        }
        try {
            return Optional.of(
                    inUse(
                            vault,
                            (tx, ref, open) ->
                                    sessions.timeLeft(tx, ref).orElseThrow(OpenVaults::locked)));
        } catch (RuntimeException e) {
            drop(vault);
            return Optional.empty();
        } finally {
            vault.endUse();
        }
    }

    /**
     * No new use starts from now on. The rest is in another thread, because the caller can be in a
     * use of this vault, and a lock must not wait for running work. A second call does nothing.
     */
    void drop(OpenVault vault) {
        if (places.startClosing(vault)) {
            Thread.ofVirtual().name("vault-drop").start(() -> close(vault));
        }
    }

    private void close(OpenVault vault) {
        try {
            vault.overwriteKey();
            hooks.closed().accept(vault.id());
        } catch (RuntimeException e) {
            SafeLog.error(LogEvent.VAULT_CLOSE_FAILED, e);
        } finally {
            places.free(vault.id());
        }
    }

    /** After a fault InstanceGuard is not ready and calls again. */
    void instanceLockLost(@Observes InstanceLockLost event) {
        if (!dropAll()) {
            throw new IllegalStateException("a vault is still in use");
        }
    }

    /** The session rows stay. A use that takes too long ends with the process. */
    void end(@Observes ShutdownEvent event) {
        ended = true;
        dropAll();
    }

    private boolean dropAll() {
        places.all().forEach(this::drop);
        return places.waitUntilEmpty();
    }

    private static Refusal locked() {
        return new Refusal(ErrorCode.VAULT_LOCKED);
    }
}
