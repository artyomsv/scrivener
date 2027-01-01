package docvault.service.session;

import docvault.crypto.KeyBytes;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.Sql;
import docvault.service.session.dao.VaultSessionDao;
import docvault.service.vault.VaultId;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.BooleanSupplier;

/**
 * {@link OpenVaults} over the shared database, with made-up users. The timer runs only when a test
 * says so, and the test sets the times in the session rows. So no test waits for a time.
 */
public final class TestMemory implements AutoCloseable {

    /** Work that the timer got. */
    record Alarm(Duration time, Runnable work) {}

    public static final Duration IDLE = Duration.ofMinutes(15);

    private static final VaultSessionDao SESSIONS = new VaultSessionDao();
    private static final String LOGIN = "TEST-login";

    /** Far more than any step of a test needs. Only a fault waits so long. */
    private static final Duration LONG = Duration.ofSeconds(30);

    public final TestVaults users;

    /** "opened" and "closed" with the ID of the vault, in the order of the events. */
    final BlockingQueue<String> events = new LinkedBlockingQueue<>();

    final BlockingQueue<Alarm> alarms = new LinkedBlockingQueue<>();

    volatile boolean mayOpen = true;

    /** What happens after the check of the session and before the vault is in the list. */
    volatile Runnable beforeListed = () -> {};

    /** What an observer does with the event before it is in {@link #events}. */
    volatile Runnable onOpened = () -> {};

    volatile Runnable onClosed = () -> {};

    private final OneConnection connections;

    private final Map<VaultId, String> owners = new ConcurrentHashMap<>();

    public final OpenVaults vaults;

    public TestMemory(int most) {
        this(most, new TestVaults(), new OneConnection(4));
    }

    /** With other connections, for a second process. */
    public TestMemory(int most, TestVaults users, OneConnection connections) {
        this.users = users;
        this.connections = connections;
        VaultHooks hooks =
                new VaultHooks(
                        () -> {
                            beforeListed.run();
                            return mayOpen;
                        },
                        id -> {
                            onOpened.run();
                            events.add("opened " + id.value());
                        },
                        id -> {
                            onClosed.run();
                            events.add("closed " + id.value());
                        },
                        (time, work) -> alarms.add(new Alarm(time, work)));
        vaults =
                new OpenVaults(
                        connections.of(() -> ""),
                        new SessionCheck(new Vaults(new VaultDao()), SESSIONS),
                        hooks,
                        most);
    }

    /** The vault of a new user, open with a new key and one session. */
    public VaultRef open() {
        String user = users.add();
        return open(user);
    }

    public VaultRef open(String user) {
        VaultRef vault = users.load(user);
        owners.put(vault.id(), user);
        try (KeyBytes key = KeyBytes.random()) {
            vaults.open(vault, user, VaultKeys.only(key), () -> addSession(user, IDLE));
        }
        return vault;
    }

    public SessionName addSession(String user, Duration idle) {
        return addSession(user, new SessionName(lookupId(), LOGIN), idle);
    }

    /** The session of a cookie that the test knows. */
    SessionName addSession(String user, SessionName name, Duration idle) {
        users.with(
                user,
                (tx, vault) -> {
                    SESSIONS.add(tx, vault, row(name), idle);
                    return vault;
                });
        return name;
    }

    private static NewSession row(SessionName name) {
        return new NewSession(
                new VaultSessionId(UUID.randomUUID()),
                name.lookupId(),
                name.sid(),
                DeviceType.OTHER,
                new byte[] {1},
                Instant.now().plus(Duration.ofHours(1)).truncatedTo(ChronoUnit.MILLIS));
    }

    private static byte[] lookupId() {
        UUID random = UUID.randomUUID();
        return ByteBuffer.allocate(32)
                .putLong(random.getMostSignificantBits())
                .putLong(random.getLeastSignificantBits())
                .array();
    }

    /** What the lock does first. */
    public void deleteSessions(VaultRef vault) {
        change(vault, "DELETE FROM session.vault_session");
    }

    /** The idle end of all sessions is now. */
    public void endSessions(VaultRef vault) {
        change(vault, "UPDATE session.vault_session SET idle_ends_at = now()");
    }

    public void change(VaultRef vault, String sql) {
        users.asUser(userOf(vault), tx -> tx.update(sql, Binder.NONE));
    }

    /** For work with the worker role. It has no user. */
    public Sql sql() {
        return connections.of(() -> "");
    }

    /** For the work of a request of this user. */
    Sql sqlOf(String user) {
        return connections.of(() -> user);
    }

    /** How many transactions of open vaults began, with each repeated one. */
    public int tries() {
        return connections.tries();
    }

    /** The next transaction of a user does its work and then fails with this SQLSTATE. */
    public void failNextCommit(String state) {
        connections.failNextCommit(state);
    }

    /**
     * The thread of the next transaction of a user stops after its commit and waits for this work.
     * The work has its own thread, because no thread may have two transactions.
     */
    void afterNextCommit(Runnable work) {
        connections.afterNextCommit(() ->
                CompletableFuture.runAsync(work, run -> Thread.ofVirtual().start(run))
                        .orTimeout(LONG.toSeconds(), TimeUnit.SECONDS)
                        .join());
    }

    /** What the check at the start of a request says. */
    boolean isOpenFor(VaultRef vault, SessionName session) {
        return vaults.isOpen(stored(vault, session));
    }

    StoredSession stored(VaultRef vault, SessionName session) {
        return users.asUser(
                        userOf(vault), tx -> SESSIONS.valid(tx, session.lookupId(), session.sid()))
                .orElseThrow();
    }

    public String userOf(VaultRef vault) {
        return owners.get(vault.id());
    }

    /** The object itself, which no code of the service may keep. */
    OpenVault objectOf(VaultRef vault) {
        return vaults.withVault(vault.id(), (tx, ref, open) -> open);
    }

    /** The one array that holds the key. The test reads it and does not change it. */
    static byte[] keyArray(OpenVault vault) {
        try {
            Field key = OpenVault.class.getDeclaredField("vaultKey");
            key.setAccessible(true);
            Field bytes = KeyBytes.class.getDeclaredField("bytes");
            bytes.setAccessible(true);
            return (byte[]) bytes.get(key.get(vault));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static ReentrantReadWriteLock lockOf(OpenVault vault) {
        try {
            Field uses = OpenVault.class.getDeclaredField("uses");
            uses.setAccessible(true);
            return (ReentrantReadWriteLock) uses.get(vault);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static String opened(VaultRef vault) {
        return "opened " + vault.id().value();
    }

    static String closed(VaultRef vault) {
        return "closed " + vault.id().value();
    }

    /** The next event. */
    public String event() {
        return next(events);
    }

    /** The next work of the timer, which has not run yet. */
    Alarm alarm() {
        return next(alarms);
    }

    static <T> T next(BlockingQueue<T> queue) {
        try {
            T found = queue.poll(LONG.toSeconds(), TimeUnit.SECONDS);
            if (found == null) {
                throw new IllegalStateException("nothing came");
            }
            return found;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** Asks again until another thread has done its step. */
    static void until(BooleanSupplier done) {
        Instant end = Instant.now().plus(LONG);
        while (!done.getAsBoolean()) {
            if (Instant.now().isAfter(end)) {
                throw new IllegalStateException("it did not happen");
            }
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    /** Asks the database, also when the vault is not in memory. */
    boolean isValid(VaultRef vault, SessionName session) {
        return users.asUser(
                        userOf(vault), tx -> SESSIONS.valid(tx, session.lookupId(), session.sid()))
                .isPresent();
    }

    public boolean isOpen(VaultId id) {
        return vaults.openNow().contains(id);
    }

    @Override
    public void close() {
        connections.close();
        users.close();
    }
}
