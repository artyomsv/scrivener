package docvault.service.period.dao;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.ContentPart;
import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.NotOpened;
import docvault.crypto.Suite1;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.service.db.Binder;
import docvault.service.db.Work;
import docvault.service.period.FilingContentV1;
import docvault.service.period.FilingFormat;
import docvault.service.period.FilingId;
import docvault.service.period.LockedFiling;
import docvault.service.period.PeriodId;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.TwoTransactions;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** T-ISO-06 for a DAO: no return of another user. Also the versions of a return with their keys. */
@Covers("NFR-12")
class FilingDaoTest {

    private static final FilingDao DAO = new FilingDao();
    private static final PeriodDao PERIODS = new PeriodDao();
    private static final DataKeyDao KEYS = new DataKeyDao();
    private static final String ROW = "SELECT f::text FROM vault.filing f";
    private static final byte[] CONTENT = {1, 0};
    private static final byte[] NEXT_CONTENT = {1, 1};
    private static final byte[] OTHER_CONTENT = {1, 4};
    private static final byte[] KEY = {1, 2};
    private static final byte[] NEXT_KEY = {1, 3};

    private static TestVaults vaults;
    private static TwoTransactions two;

    private String user;
    private PeriodId period;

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

    @BeforeEach
    void addPeriod() {
        user = vaults.add();
        period = addPeriod(user);
    }

    @Test
    void aReturnComesBackWithTheKeyOfItsVersion() {
        assertEquals(Optional.empty(), ofPeriod(user, period));
        FilingId id = addWithKey(user, period);

        assertFiling(id, 1, CONTENT, KEY);

        // The old key is still there, as for a moment in the transaction of an update.
        assertTrue(update(user, id, 1, NEXT_CONTENT));
        addKey(user, id, 2, NEXT_KEY);
        assertFiling(id, 2, NEXT_CONTENT, NEXT_KEY);
    }

    @Test
    void anOldVersionChangesNothing() {
        FilingId id = addWithKey(user, period);
        assertTrue(update(user, id, 1, NEXT_CONTENT));
        addKey(user, id, 2, NEXT_KEY);

        for (int version : new int[] {0, 1, 3}) {
            assertFalse(update(user, id, version, OTHER_CONTENT));
        }

        assertFiling(id, 2, NEXT_CONTENT, NEXT_KEY);
    }

    /** Both have seen the version 1. The second one waits, and then its version is old. */
    @Test
    void ofTwoWritersAtTheSameTimeOneGetsAConflict() throws Exception {
        FilingId id = addWithKey(user, period);
        addKey(user, id, 2, NEXT_KEY);

        assertFalse(
                two.secondWaits(
                        user,
                        (tx, vault) -> DAO.update(tx, vault, id, 1, NEXT_CONTENT),
                        (tx, vault) -> DAO.update(tx, vault, id, 1, OTHER_CONTENT)));

        assertFiling(id, 2, NEXT_CONTENT, NEXT_KEY);
    }

    @Test
    void aPeriodHasOneReturnAtMost() throws Exception {
        FilingId id = addWithKey(user, period);
        assertFalse(add(user, newId(), period, OTHER_CONTENT));
        assertFiling(id, 1, CONTENT, KEY);

        PeriodId other = addPeriod(user);
        assertFalse(
                two.secondWaits(
                        user,
                        (tx, vault) -> DAO.add(tx, vault, newId(), other, CONTENT),
                        (tx, vault) -> DAO.add(tx, vault, newId(), other, OTHER_CONTENT)));
    }

    /** A lost key is a fault. The user must not hear that the return does not exist. */
    @Test
    void aReturnWithoutItsKeyIsAFault() {
        FilingId id = newId();
        assertTrue(add(user, id, period, CONTENT));

        assertThrows(IllegalStateException.class, () -> one(user, id));
        assertThrows(IllegalStateException.class, () -> ofPeriod(user, period));
    }

    /** User B holds the proof of the vault of A, which no code can really do. */
    @Test
    void theVaultOfAnotherUserIsRefused() {
        String b = vaults.add();
        FilingId id = addWithKey(user, period);
        PeriodId empty = addPeriod(user);
        VaultRef vaultOfA = vaults.load(user);

        assertTrue(vaults.asUser(b, tx -> DAO.one(tx, vaultOfA, id)).isEmpty());
        assertTrue(vaults.asUser(b, tx -> DAO.ofPeriod(tx, vaultOfA, period)).isEmpty());
        assertFalse(
                vaults.holds(
                        b, vaultOfA, (tx, vault) -> DAO.update(tx, vault, id, 1, NEXT_CONTENT)));
        assertRefused(b, tx -> DAO.add(tx, vaultOfA, newId(), empty, CONTENT));

        assertFiling(id, 1, CONTENT, KEY);
        assertEquals(Optional.empty(), ofPeriod(user, empty));
    }

    /** The IDs are right, but the vault is the own one. */
    @Test
    void aReturnOfAnotherVaultIsNotFound() {
        String b = vaults.add();
        FilingId id = addWithKey(user, period);

        assertEquals(Optional.empty(), one(b, id));
        assertEquals(Optional.empty(), ofPeriod(b, period));
        assertEquals(
                Optional.of(id), vaults.with(user, (tx, own) -> DAO.idOfPeriod(tx, own, period)));
        assertEquals(
                Optional.empty(), vaults.with(b, (tx, own) -> DAO.idOfPeriod(tx, own, period)));
        assertFalse(update(b, id, 1, NEXT_CONTENT));
        assertRefused(b, tx -> DAO.add(tx, TestVaults.mine(tx), newId(), period, CONTENT));

        assertFiling(id, 1, CONTENT, KEY);
    }

    /** The search looks for the bytes in the form in which PostgreSQL writes a whole row. */
    @Test
    void anOwnEntryIsNotReadableInTheRow() throws NotOpened {
        FilingFormat format = new FilingFormat();
        byte[] opened = format.write(canaries());
        FilingId id = newId();
        LockContext context =
                new LockContext.Content(
                        vaults.load(user).id().value(),
                        format.recordType(),
                        id.value(),
                        ContentPart.CONTENT,
                        1);

        try (KeyBytes key = KeyBytes.random()) {
            // The search finds the texts when the service forgets the lock.
            String other = vaults.add();
            assertTrue(add(other, newId(), addPeriod(other), withoutALock(opened)));
            assertTrue(row(other).contains(hex("CANARY-note")));
            assertTrue(row(other).contains(hex("\"0.01\"")));

            assertTrue(add(user, id, period, new Suite1().lock(key, opened, context)));
            assertFalse(row(user).contains(hex("CANARY")));
            assertFalse(row(user).contains(hex("\"0.01\"")));
            addKey(user, id, 1, KEY);
            byte[] envelope = one(user, id).orElseThrow().record().lockedContent();
            assertEquals(
                    canaries(),
                    format.read(envelope[0], new Suite1().open(key, envelope, context)));
        }
    }

    private static FilingContentV1 canaries() {
        OwnEntry entry =
                new OwnEntry(
                        "CANARY-field",
                        Optional.of(new Money(new BigDecimal("0.01"), "CHF")),
                        Optional.empty(),
                        Optional.of("CANARY-note"));
        return new FilingContentV1("CANARY-version", List.of(entry), Optional.empty());
    }

    private static byte[] withoutALock(byte[] opened) {
        return ByteBuffer.allocate(1 + opened.length).put((byte) 1).put(opened).array();
    }

    /** The only return of the user, with each column. */
    private static String row(String sub) {
        Optional<String> text =
                vaults.asUser(sub, tx -> tx.one(ROW, Binder.NONE, row -> row.getString(1)));
        return text.orElseThrow();
    }

    private static String hex(String text) {
        return HexFormat.of().formatHex(text.getBytes(StandardCharsets.UTF_8));
    }

    private static FilingId newId() {
        return new FilingId(UUID.randomUUID());
    }

    private static PeriodId addPeriod(String sub) {
        return vaults.with(
                sub,
                (tx, vault) -> {
                    PeriodId id = new PeriodId(UUID.randomUUID());
                    PERIODS.add(tx, vault, id, CONTENT);
                    return id;
                });
    }

    private static boolean add(String sub, FilingId id, PeriodId period, byte[] content) {
        return vaults.holds(sub, (tx, vault) -> DAO.add(tx, vault, id, period, content));
    }

    private static FilingId addWithKey(String sub, PeriodId period) {
        FilingId id = newId();
        assertTrue(add(sub, id, period, CONTENT));
        addKey(sub, id, 1, KEY);
        return id;
    }

    private static void addKey(String sub, FilingId id, int version, byte[] key) {
        DataKeyName name = new DataKeyName("filing", id.value(), ContentPart.CONTENT, version);
        vaults.with(
                sub,
                (tx, vault) -> {
                    KEYS.add(tx, vault, name, key);
                    return id;
                });
    }

    private static Optional<LockedFiling> one(String sub, FilingId id) {
        return vaults.with(sub, (tx, vault) -> DAO.one(tx, vault, id));
    }

    private static Optional<LockedFiling> ofPeriod(String sub, PeriodId id) {
        return vaults.with(sub, (tx, vault) -> DAO.ofPeriod(tx, vault, id));
    }

    private static boolean update(String sub, FilingId id, int version, byte[] content) {
        return vaults.holds(sub, (tx, vault) -> DAO.update(tx, vault, id, version, content));
    }

    private static void assertRefused(String sub, Work<Boolean> work) {
        Refusal refusal = assertThrows(Refusal.class, () -> vaults.asUser(sub, work));
        assertEquals(ErrorCode.INTERNAL_ERROR, refusal.code());
    }

    /** Both ways to the return give the same. */
    private void assertFiling(FilingId id, int version, byte[] content, byte[] key) {
        for (LockedFiling found :
                List.of(one(user, id).orElseThrow(), ofPeriod(user, period).orElseThrow())) {
            LockedRecord record = found.record();
            assertEquals(period, found.periodId());
            assertEquals(id.value(), record.id());
            assertEquals(version, record.version());
            assertArrayEquals(content, record.lockedContent());
            assertArrayEquals(key, record.lockedKey());
            assertEquals(1, record.keyEpoch());
        }
    }
}
