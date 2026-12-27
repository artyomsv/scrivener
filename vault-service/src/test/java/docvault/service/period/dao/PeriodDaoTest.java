package docvault.service.period.dao;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.ContentPart;
import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.NotOpened;
import docvault.crypto.Suite1;
import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.period.PeriodContentV1;
import docvault.service.period.PeriodContentV1.NotNeeded;
import docvault.service.period.PeriodFormat;
import docvault.service.period.PeriodId;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** T-ISO-06 for a DAO: no period of another user. Also the versions of a period with their keys. */
@Covers("NFR-12")
class PeriodDaoTest {

    private static final PeriodDao DAO = new PeriodDao();
    private static final DataKeyDao KEYS = new DataKeyDao();
    private static final String ROW = "SELECT p::text FROM vault.period p";
    private static final byte[] CONTENT = {1, 0};
    private static final byte[] NEXT_CONTENT = {1, 1};
    private static final byte[] KEY = {1, 2};
    private static final byte[] NEXT_KEY = {1, 3};

    private static TestVaults vaults;

    @BeforeAll
    static void connect() {
        vaults = new TestVaults();
    }

    @AfterAll
    static void close() {
        vaults.close();
    }

    @Test
    void aPeriodComesBackWithTheKeyOfItsVersion() {
        String user = vaults.add();
        PeriodId id = add(user);

        assertRecord(id, 1, CONTENT, KEY, one(user, id).orElseThrow());

        // The old key is still there, as for a moment in the transaction of an update.
        assertTrue(update(user, id, 1));
        addKey(user, id, 2, NEXT_KEY);
        assertRecord(id, 2, NEXT_CONTENT, NEXT_KEY, one(user, id).orElseThrow());
        assertEquals(1, vaults.with(user, DAO::all).size());
    }

    @Test
    void anOldVersionChangesNothing() {
        String user = vaults.add();
        PeriodId id = add(user);
        assertTrue(update(user, id, 1));
        addKey(user, id, 2, NEXT_KEY);

        for (int version : new int[] {0, 1, 3}) {
            assertFalse(
                    vaults.holds(user, (tx, vault) -> DAO.update(tx, vault, id, version, CONTENT)));
        }

        assertRecord(id, 2, NEXT_CONTENT, NEXT_KEY, one(user, id).orElseThrow());
    }

    @Test
    void theListHasEachPeriodInTheOrderOfTheirCreation() {
        String user = vaults.add();
        assertEquals(List.of(), vaults.with(user, DAO::all));
        PeriodId first = add(user);
        PeriodId second = add(user);
        PeriodId third = add(user);

        assertEquals(
                List.of(first.value(), second.value(), third.value()),
                vaults.with(user, DAO::all).stream().map(LockedRecord::id).toList());

        assertTrue(delete(user, second));
        assertFalse(delete(user, second));
        assertEquals(Optional.empty(), one(user, second));
        assertEquals(2, vaults.with(user, DAO::all).size());
    }

    /** The list still names it. The user must not hear that the period does not exist. */
    @Test
    void aPeriodWithoutItsKeyIsStillThere() {
        String user = vaults.add();
        PeriodId id = add(user);
        assertTrue(vaults.holds(user, (tx, vault) -> KEYS.delete(tx, vault, name(id, 1))));

        LockedRecord left = one(user, id).orElseThrow();
        assertEquals(id.value(), left.id());
        assertNull(left.lockedKey());
    }

    /** User B holds the proof of the vault of A, which no code can really do. */
    @Test
    void theVaultOfAnotherUserIsRefused() {
        String a = vaults.add();
        String b = vaults.add();
        PeriodId id = add(a);
        VaultRef vaultOfA = vaults.load(a);

        assertEquals(List.of(), vaults.asUser(b, tx -> DAO.all(tx, vaultOfA)));
        assertTrue(vaults.asUser(b, tx -> DAO.one(tx, vaultOfA, id)).isEmpty());
        assertFalse(
                vaults.holds(
                        b, vaultOfA, (tx, vault) -> DAO.update(tx, vault, id, 1, NEXT_CONTENT)));
        assertFalse(vaults.holds(b, vaultOfA, (tx, vault) -> DAO.delete(tx, vault, id)));
        Refusal refusal =
                assertThrows(Refusal.class, () -> vaults.asUser(b, tx -> add(tx, vaultOfA)));
        assertEquals(ErrorCode.INTERNAL_ERROR, refusal.code());
        assertRecord(id, 1, CONTENT, KEY, one(a, id).orElseThrow());
    }

    /** The ID is right, but the vault is the own one. */
    @Test
    void aPeriodOfAnotherVaultIsNotFound() {
        String a = vaults.add();
        String b = vaults.add();
        PeriodId id = add(a);

        assertEquals(Optional.empty(), one(b, id));
        assertFalse(update(b, id, 1));
        assertFalse(delete(b, id));
        assertRecord(id, 1, CONTENT, KEY, one(a, id).orElseThrow());
    }

    /** The search looks for the bytes in the form in which PostgreSQL writes a whole row. */
    @Test
    void theYearIsNotReadableInTheRow() throws NotOpened {
        String user = vaults.add();
        PeriodFormat format = new PeriodFormat();
        PeriodContentV1 content =
                new PeriodContentV1(
                        1970, "CANARY-pack", List.of(new NotNeeded("CANARY-item", Instant.EPOCH)));
        byte[] opened = format.write(content);
        PeriodId id = new PeriodId(UUID.randomUUID());
        LockContext context =
                new LockContext.Content(
                        vaults.load(user).id().value(),
                        format.recordType(),
                        id.value(),
                        ContentPart.CONTENT,
                        1);

        try (KeyBytes key = KeyBytes.random()) {
            store(user, id, withoutALock(opened));
            assertTrue(row(user).contains(hex("\"year\":1970")));
            assertTrue(row(user).contains(hex("CANARY")));
            assertTrue(delete(user, id));

            store(user, id, new Suite1().lock(key, opened, context));
            assertFalse(row(user).contains(hex("\"year\"")));
            assertFalse(row(user).contains(hex("CANARY")));
            addKey(user, id, 1, KEY);
            byte[] envelope = one(user, id).orElseThrow().lockedContent();
            assertEquals(
                    content, format.read(envelope[0], new Suite1().open(key, envelope, context)));
        }
    }

    private static void store(String user, PeriodId id, byte[] bytes) {
        vaults.with(
                user,
                (tx, vault) -> {
                    DAO.add(tx, vault, id, bytes);
                    return id;
                });
    }

    /** What a DAO would write if the service forgot the lock. */
    private static byte[] withoutALock(byte[] opened) {
        return ByteBuffer.allocate(1 + opened.length).put((byte) 1).put(opened).array();
    }

    /** The only period of the user, with each column. */
    private static String row(String user) {
        Optional<String> text =
                vaults.asUser(user, tx -> tx.one(ROW, Binder.NONE, row -> row.getString(1)));
        return text.orElseThrow();
    }

    private static String hex(String text) {
        return HexFormat.of().formatHex(text.getBytes(StandardCharsets.UTF_8));
    }

    private static PeriodId add(String user) {
        return vaults.with(user, PeriodDaoTest::add);
    }

    private static PeriodId add(Tx tx, VaultRef vault) {
        PeriodId id = new PeriodId(UUID.randomUUID());
        DAO.add(tx, vault, id, CONTENT);
        KEYS.add(tx, vault, name(id, 1), KEY);
        return id;
    }

    private static void addKey(String user, PeriodId id, int version, byte[] key) {
        vaults.with(
                user,
                (tx, vault) -> {
                    KEYS.add(tx, vault, name(id, version), key);
                    return id;
                });
    }

    private static DataKeyName name(PeriodId id, int version) {
        return new DataKeyName("period", id.value(), ContentPart.CONTENT, version);
    }

    private static Optional<LockedRecord> one(String user, PeriodId id) {
        return vaults.with(user, (tx, vault) -> DAO.one(tx, vault, id));
    }

    private static boolean update(String user, PeriodId id, int version) {
        return vaults.with(user, (tx, vault) -> DAO.update(tx, vault, id, version, NEXT_CONTENT));
    }

    private static boolean delete(String user, PeriodId id) {
        return vaults.with(user, (tx, vault) -> DAO.delete(tx, vault, id));
    }

    private static void assertRecord(
            PeriodId id, int version, byte[] content, byte[] key, LockedRecord found) {
        assertEquals(id.value(), found.id());
        assertEquals(version, found.version());
        assertArrayEquals(content, found.lockedContent());
        assertArrayEquals(key, found.lockedKey());
        assertEquals(1, found.keyEpoch());
    }
}
