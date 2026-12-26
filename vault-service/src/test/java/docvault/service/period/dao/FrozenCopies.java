package docvault.service.period.dao;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.crypto.ContentPart;
import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.NotOpened;
import docvault.crypto.Suite1;
import docvault.service.content.TestFrozenFiling;
import docvault.service.db.Tx;
import docvault.service.period.FilingId;
import docvault.service.period.FrozenFilingContentV1;
import docvault.service.period.FrozenFilingFormat;
import docvault.service.period.FrozenFilingId;
import docvault.service.period.LockedFrozenFiling;
import docvault.service.period.PeriodId;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Frozen copies of made-up users. The keys in the database are made up; a test holds the real one.
 */
final class FrozenCopies implements AutoCloseable {

    static final FrozenFilingDao DAO = new FrozenFilingDao();
    static final byte[] CONTENT = {1, 0};
    static final byte[] KEY = {1, 2};

    private static final DataKeyDao KEYS = new DataKeyDao();
    private static final FrozenFilingFormat FORMAT = new FrozenFilingFormat();
    private static final Suite1 SUITE = new Suite1();

    final TestVaults vaults = new TestVaults();

    /** A new period with its return. */
    FilingId addFiling(String user) {
        return vaults.with(
                user,
                (tx, vault) -> {
                    PeriodId period = new PeriodId(UUID.randomUUID());
                    FilingId id = new FilingId(UUID.randomUUID());
                    new PeriodDao().add(tx, vault, period, CONTENT);
                    assertTrue(new FilingDao().add(tx, vault, id, period, CONTENT));
                    return id;
                });
    }

    static FrozenFilingId add(Tx tx, VaultRef vault, FilingId filing, byte[] content) {
        FrozenFilingId id = new FrozenFilingId(UUID.randomUUID());
        DAO.add(tx, vault, id, filing, content);
        return id;
    }

    static void addKey(Tx tx, VaultRef vault, FrozenFilingId id, int version, byte[] key) {
        KEYS.add(tx, vault, keyName(id, version), key);
    }

    static void replaceKey(Tx tx, VaultRef vault, FrozenFilingId id, byte[] key) {
        assertTrue(KEYS.delete(tx, vault, keyName(id, 1)));
        addKey(tx, vault, id, 1, key);
    }

    private static DataKeyName keyName(FrozenFilingId id, int version) {
        return new DataKeyName("frozen_filing", id.value(), ContentPart.CONTENT, version);
    }

    FrozenFilingId addWithKey(String user, FilingId filing) {
        return vaults.with(
                user,
                (tx, vault) -> {
                    FrozenFilingId id = add(tx, vault, filing, CONTENT);
                    addKey(tx, vault, id, 1, KEY);
                    return id;
                });
    }

    /** With the content of {@link TestFrozenFiling}, really locked. */
    FrozenFilingId addLocked(String user, FilingId filing, KeyBytes key) {
        byte[] opened = FORMAT.write(TestFrozenFiling.CONTENT);
        return vaults.with(
                user,
                (tx, vault) -> {
                    FrozenFilingId id = new FrozenFilingId(UUID.randomUUID());
                    DAO.add(tx, vault, id, filing, SUITE.lock(key, opened, context(vault, id)));
                    addKey(tx, vault, id, 1, KEY);
                    return id;
                });
    }

    /** Locks other bytes for this copy. */
    byte[] lock(String user, FrozenFilingId id, KeyBytes key, byte[] opened) {
        return SUITE.lock(key, opened, context(vaults.load(user), id));
    }

    FrozenFilingContentV1 open(String user, FrozenFilingId id, KeyBytes key) throws NotOpened {
        byte[] envelope = record(user, id).lockedContent();
        return FORMAT.read(envelope[0], SUITE.open(key, envelope, context(vaults.load(user), id)));
    }

    private static LockContext context(VaultRef vault, FrozenFilingId id) {
        return new LockContext.Content(
                vault.id().value(), FORMAT.recordType(), id.value(), ContentPart.CONTENT, 1);
    }

    Optional<LockedFrozenFiling> one(String user, FrozenFilingId id) {
        return vaults.with(user, (tx, vault) -> DAO.one(tx, vault, id));
    }

    LockedRecord record(String user, FrozenFilingId id) {
        return one(user, id).orElseThrow().record();
    }

    List<LockedFrozenFiling> ofFiling(String user, FilingId id) {
        return vaults.with(user, (tx, vault) -> DAO.ofFiling(tx, vault, id));
    }

    boolean delete(String user, FrozenFilingId id) {
        return vaults.holds(user, (tx, vault) -> DAO.delete(tx, vault, id));
    }

    void assertCopy(String user, FrozenFilingId id, byte[] content, byte[] key) {
        LockedRecord record = record(user, id);
        assertEquals(id.value(), record.id());
        assertEquals(1, record.version());
        assertArrayEquals(content, record.lockedContent());
        assertArrayEquals(key, record.lockedKey());
        assertEquals(1, record.keyEpoch());
    }

    @Override
    public void close() {
        vaults.close();
    }
}
