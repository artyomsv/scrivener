package docvault.service.period;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.crypto.ContentPart;
import docvault.service.db.Binder;
import docvault.service.db.Orphans;
import docvault.service.db.Tx;
import docvault.service.period.dao.FilingDao;
import docvault.service.period.dao.PeriodDao;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.RecordName;
import docvault.service.vault.TestDataKeys;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.TwoTransactions;
import docvault.service.vault.dao.VaultRef;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** A deleted period leaves no row and no data key of its own. */
class PeriodDeletionTest {

    private static final PeriodDao PERIODS = new PeriodDao();
    private static final FilingDao FILINGS = new FilingDao();
    private static final DataKeyDao KEYS = new DataKeyDao();
    private static final PeriodDeletion DELETION =
            new PeriodDeletion(PERIODS, TestDataKeys.create());

    private static final String ADD_FROZEN =
            """
            INSERT INTO vault.frozen_filing (id, vault_id, filing_id, locked_content)
            VALUES (?, ?, ?, '\\x01')
            """;

    /** Periods, returns, frozen returns and data keys. */
    private static final String COUNTS =
            """
            SELECT concat_ws(' ', (SELECT count(*) FROM vault.period),
                             (SELECT count(*) FROM vault.filing),
                             (SELECT count(*) FROM vault.frozen_filing),
                             (SELECT count(*) FROM vault.data_key))
            """;

    private static final byte[] BYTES = {1, 0};

    private static TestVaults vaults;
    private static TwoTransactions two;

    @BeforeAll
    static void connect() {
        vaults = new TestVaults();
        two = new TwoTransactions(vaults);
    }

    @AfterAll
    static void close() {
        two.close();
        vaults.close();
    }

    @Test
    void theKeysOfThePeriodItsReturnAndItsCopiesGo() throws Exception {
        String user = vaults.add();
        PeriodId id = vaults.with(user, PeriodDeletionTest::addWithAReturn);
        vaults.with(user, PeriodDeletionTest::addWithAReturn);
        // Two versions of the period have a key, as in the transaction of an update.
        vaults.with(user, (tx, vault) -> addKey(tx, vault, "period", id.value(), 2));
        assertEquals("2 2 4 9", counts(user));

        assertTrue(delete(user, id));

        assertEquals("1 1 2 4", counts(user));
        assertEquals(List.of(), Orphans.in(sql -> vaults.asUser(user, tx -> Orphans.ask(tx, sql))));
        assertFalse(delete(user, id));
        assertEquals("1 1 2 4", counts(user));
    }

    @Test
    void aPeriodWithoutAReturnGoes() {
        String user = vaults.add();
        PeriodId id = vaults.with(user, PeriodDeletionTest::addPeriod);
        assertEquals("1 0 0 1", counts(user));

        assertTrue(delete(user, id));

        assertEquals("0 0 0 0", counts(user));
    }

    /** The ID is right, but the vault is the own one. Then B holds the proof of the vault of A. */
    @Test
    void anotherUserDeletesNothing() {
        String a = vaults.add();
        String b = vaults.add();
        PeriodId id = vaults.with(a, PeriodDeletionTest::addWithAReturn);
        VaultRef vaultOfA = vaults.load(a);

        assertFalse(delete(b, id));
        assertFalse(vaults.holds(b, vaultOfA, (tx, vault) -> DELETION.delete(tx, vault, id)));

        assertEquals("1 1 2 4", counts(a));
    }

    /** Without the lock, the deletion does not see the new return, and its keys stay. */
    @Test
    void aReturnThatComesAtTheSameTimeLeavesNoKey() throws Exception {
        String user = vaults.add();
        PeriodId id = vaults.with(user, PeriodDeletionTest::addPeriod);

        assertTrue(
                two.secondWaits(
                        user,
                        (tx, vault) -> addReturn(tx, vault, id),
                        (tx, vault) -> DELETION.delete(tx, vault, id)));

        assertEquals("0 0 0 0", counts(user));
    }

    /** The key of the new version is not there yet when the deletion starts. */
    @Test
    void aVersionThatComesAtTheSameTimeLeavesNoKey() throws Exception {
        String user = vaults.add();
        PeriodId id = vaults.with(user, PeriodDeletionTest::addPeriod);
        FilingId filing = vaults.with(user, (tx, vault) -> addReturn(tx, vault, id));

        assertTrue(
                two.secondWaits(
                        user,
                        (tx, vault) -> {
                            assertTrue(FILINGS.update(tx, vault, filing, 1, BYTES));
                            return addKey(tx, vault, "filing", filing.value(), 2);
                        },
                        (tx, vault) -> DELETION.delete(tx, vault, id)));

        assertEquals("0 0 0 0", counts(user));
    }

    @Test
    void aFrozenCopyThatComesAtTheSameTimeLeavesNoKey() throws Exception {
        String user = vaults.add();
        PeriodId id = vaults.with(user, PeriodDeletionTest::addPeriod);
        FilingId filing = vaults.with(user, (tx, vault) -> addReturn(tx, vault, id));

        assertTrue(
                two.secondWaits(
                        user,
                        (tx, vault) -> addCopy(tx, vault, filing),
                        (tx, vault) -> DELETION.delete(tx, vault, id)));

        assertEquals("0 0 0 0", counts(user));
    }

    /** The planted fault: a deletion that takes no lock before it deletes the keys. */
    @Test
    void withoutTheLocksTheKeysStay() throws Exception {
        String user = vaults.add();
        PeriodId id = vaults.with(user, PeriodDeletionTest::addPeriod);
        List<RecordName> seen = List.of(new RecordName("period", id.value()));

        assertTrue(
                two.secondWaits(
                        user,
                        (tx, vault) -> addReturn(tx, vault, id),
                        (tx, vault) -> {
                            KEYS.deleteAll(tx, vault, seen);
                            return PERIODS.delete(tx, vault, id);
                        }));

        assertEquals("0 0 0 3", counts(user));
    }

    private static boolean delete(String user, PeriodId id) {
        return vaults.holds(user, (tx, vault) -> DELETION.delete(tx, vault, id));
    }

    private static PeriodId addWithAReturn(Tx tx, VaultRef vault) {
        PeriodId id = addPeriod(tx, vault);
        addReturn(tx, vault, id);
        return id;
    }

    private static PeriodId addPeriod(Tx tx, VaultRef vault) {
        PeriodId id = new PeriodId(UUID.randomUUID());
        PERIODS.add(tx, vault, id, BYTES);
        addKey(tx, vault, "period", id.value(), 1);
        return id;
    }

    /** With two frozen copies. */
    private static FilingId addReturn(Tx tx, VaultRef vault, PeriodId period) {
        FilingId id = new FilingId(UUID.randomUUID());
        assertTrue(FILINGS.add(tx, vault, id, period, BYTES));
        addKey(tx, vault, "filing", id.value(), 1);
        addCopy(tx, vault, id);
        addCopy(tx, vault, id);
        return id;
    }

    private static UUID addCopy(Tx tx, VaultRef vault, FilingId filing) {
        UUID id = UUID.randomUUID();
        tx.update(
                ADD_FROZEN,
                statement -> {
                    statement.setObject(1, id);
                    statement.setObject(2, vault.id().value());
                    statement.setObject(3, filing.value());
                });
        return addKey(tx, vault, "frozen_filing", id, 1);
    }

    private static UUID addKey(Tx tx, VaultRef vault, String type, UUID record, int version) {
        KEYS.add(tx, vault, new DataKeyName(type, record, ContentPart.CONTENT, version), BYTES);
        return record;
    }

    private static String counts(String user) {
        return vaults.asUser(user, tx -> tx.one(COUNTS, Binder.NONE, row -> row.getString(1)))
                .orElseThrow();
    }
}
