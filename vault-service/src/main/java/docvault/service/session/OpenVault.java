package docvault.service.session;

import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.MethodList;
import docvault.crypto.NotOpened;
import docvault.crypto.Suite1;
import docvault.service.db.KnownUser;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.LockedDataKey;
import docvault.service.vault.MethodId;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * The only holder of a vault key (docs/spec/01, section 11). It works with the key and never gives
 * it out. Other code gets this object from {@link OpenVaults} for one piece of work. A thread that
 * keeps it longer is refused.
 *
 * <p>At the end only the array of the key is overwritten. Nobody can promise that Java has no other
 * copy in its memory (section 19).
 */
public final class OpenVault implements KnownUser, MethodSealer {

    private static final Suite1 SUITE = new Suite1();

    private final VaultId id;

    /** Another one after each unlock with a closed vault, and after each key change. */
    private final UUID opening = UUID.randomUUID();

    private final String sub;
    private final int epoch;
    private final KeyBytes vaultKey;

    /**
     * The key of the epoch before, while a key change runs. It opens only the rows of its epoch.
     */
    private Optional<KeyBytes> oldKey = Optional.empty();

    /** Each use holds the read side. The one who overwrites the key takes the write side. */
    private final ReentrantReadWriteLock uses = new ReentrantReadWriteLock();

    /** Takes copies of the keys. The caller closes its own ones. */
    OpenVault(VaultRef vault, String sub, VaultKeys keys) {
        this(vault.id(), sub, vault.epoch(), keys.current());
        this.oldKey = keys.old().map(VaultKeys::copyOf);
    }

    private OpenVault(VaultId id, String sub, int epoch, KeyBytes vaultKey) {
        this.id = id;
        this.sub = sub;
        this.epoch = epoch;
        this.vaultKey = VaultKeys.copyOf(vaultKey);
    }

    public VaultId id() {
        return id;
    }

    /**
     * The name of this object. Work with many uses compares it, because it must not keep the object
     * itself.
     */
    public UUID opening() {
        return opening;
    }

    /** The user of the vault. */
    @Override
    public String sub() {
        return sub;
    }

    /** The number of the vault key in memory. */
    public int epoch() {
        return epoch;
    }

    /**
     * Opens a data key of this vault. The caller closes it. Only the epoch of the row says which
     * vault key opens it, and no other one is tried.
     */
    public KeyBytes openDataKey(LockedDataKey row) {
        requireUse();
        byte[] opened;
        try {
            opened =
                    SUITE.open(
                            row.epoch() == epoch - 1 ? oldKey.orElse(vaultKey) : vaultKey,
                            row.lockedKey(),
                            context(row.name(), row.epoch()));
        } catch (NotOpened e) {
            Refusal refusal = new Refusal(ErrorCode.INTERNAL_ERROR);
            refusal.initCause(e);
            throw refusal;
        }
        try {
            return KeyBytes.copyOf(opened);
        } finally {
            Arrays.fill(opened, (byte) 0);
        }
    }

    /**
     * Locks a data key for a row with the epoch of this vault. The caller does this at the end of
     * its work, in the transaction that writes the record, and never before a long stream.
     */
    public byte[] lockDataKey(DataKeyName name, KeyBytes dataKey) {
        requireUse();
        byte[] copy = dataKey.copy();
        try {
            return SUITE.lock(vaultKey, copy, context(name, epoch));
        } finally {
            Arrays.fill(copy, (byte) 0);
        }
    }

    /** The same data key for a row with the epoch of this vault. The old epoch stays in it. */
    public LockedDataKey lockAgain(LockedDataKey row, OpenVault old) {
        try (KeyBytes dataKey = old.openDataKey(row)) {
            return new LockedDataKey(
                    row.id(), row.name(), row.epoch(), lockDataKey(row.name(), dataKey));
        }
    }

    private LockContext context(DataKeyName name, int keyEpoch) {
        return new LockContext.DataKey(
                id.value(),
                name.recordType(),
                name.recordId(),
                name.part(),
                name.version(),
                keyEpoch);
    }

    @Override
    public byte[] sealTo(byte[] publicKey, MethodId method) {
        return sealer().sealTo(publicKey, method);
    }

    @Override
    public byte[] methodListCheck(MethodList list) {
        return sealer().methodListCheck(list);
    }

    @Override
    public boolean isMethodListCheck(MethodList list, byte[] check) {
        return sealer().isMethodListCheck(list, check);
    }

    private MethodSealer sealer() {
        requireUse();
        return new VaultKeySealer(id, epoch, vaultKey);
    }

    /** Refuses a thread that is in no use of this vault, also for what belongs to the vault. */
    public void requireUse() {
        if (uses.getReadHoldCount() == 0) {
            throw new IllegalStateException("an open vault outside of its use");
        }
    }

    /** Compares in constant time. */
    public boolean hasKey(KeyBytes other) {
        requireUse();
        return vaultKey.isSameAs(other);
    }

    /** True while a key change runs. Then rows of the epoch before are whole too. */
    public boolean hasOldKey() {
        requireUse();
        return oldKey.isPresent();
    }

    /** Locks the key of the epoch before, so that the next unlock finds it again. */
    public byte[] lockOldKey(OpenVault old) {
        requireUse();
        old.requireUse();
        byte[] copy = old.vaultKey.copy();
        try {
            return SUITE.lock(vaultKey, copy, oldKeyContext());
        } finally {
            Arrays.fill(copy, (byte) 0);
        }
    }

    /** True when these stored bytes give the key of the epoch before. */
    public boolean opensOldKey(OpenVault old, byte[] locked) {
        old.requireUse();
        return opensTo(old.vaultKey, locked);
    }

    /** The same for the old key that this vault still has. False when it has none. */
    public boolean opensItsOldKey(byte[] locked) {
        return hasOldKey() && opensTo(oldKey.orElseThrow(), locked);
    }

    private boolean opensTo(KeyBytes expected, byte[] locked) {
        requireUse();
        byte[] opened;
        try {
            opened = SUITE.open(vaultKey, locked, oldKeyContext());
        } catch (NotOpened e) {
            return false;
        }
        try (KeyBytes key = KeyBytes.copyOf(opened)) {
            return expected.isSameAs(key);
        } finally {
            Arrays.fill(opened, (byte) 0);
        }
    }

    private LockContext oldKeyContext() {
        return new LockContext.OldVaultKey(id.value(), epoch - 1, epoch);
    }

    /** Before anybody else can use this object. */
    void keepOldKey(OpenVault old) {
        requireUse();
        old.requireUse();
        oldKey = Optional.of(VaultKeys.copyOf(old.vaultKey));
    }

    /** Waits for the end of all uses. No row needs this key any more. */
    void forgetOldKey() {
        uses.writeLock().lock();
        try {
            oldKey.ifPresent(KeyBytes::close);
            oldKey = Optional.empty();
        } finally {
            uses.writeLock().unlock();
        }
    }

    /** The same vault with the key of the next epoch. */
    OpenVault withNextKey(KeyBytes nextKey) {
        return new OpenVault(id, sub, epoch + 1, nextKey);
    }

    /** What the row of this session gets. Only the cookie with the secret opens it. */
    byte[] lockForSession(KeyBytes sessionSecret, LockContext.Session bound) {
        requireUse();
        return SessionKeys.lock(sessionSecret, vaultKey, bound);
    }

    /** False when somebody overwrites or changes the key at this moment. */
    boolean tryToStartUse() {
        return uses.readLock().tryLock();
    }

    /** The key stays until the same thread calls {@link #endUse()}. */
    void startUse() {
        uses.readLock().lock();
    }

    void endUse() {
        uses.readLock().unlock();
    }

    /** Waits for the end of all uses. Then only this thread uses the vault, for a key change. */
    void startChange() {
        if (uses.getReadHoldCount() > 0) {
            throw new IllegalStateException("a key change inside of a use");
        }
        uses.writeLock().lock();
        uses.readLock().lock();
    }

    void endChange() {
        uses.readLock().unlock();
        uses.writeLock().unlock();
    }

    /** Waits for the end of all uses. A use that comes later finds no key. */
    void overwriteKey() {
        uses.writeLock().lock();
        try {
            vaultKey.close();
            oldKey.ifPresent(KeyBytes::close);
        } finally {
            uses.writeLock().unlock();
        }
    }

    @Override
    public String toString() {
        return "OpenVault[" + id.value() + ", epoch " + epoch + "]";
    }
}
