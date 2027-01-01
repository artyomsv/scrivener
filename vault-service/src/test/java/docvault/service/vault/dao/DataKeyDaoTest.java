package docvault.service.vault.dao;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.ContentPart;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.LockedDataKey;
import docvault.service.vault.RecordName;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** T-ISO-06 for a DAO: no key goes into the vault of another user, and none comes out of it. */
@Covers("NFR-12")
class DataKeyDaoTest {

    private static final DataKeyDao DAO = new DataKeyDao();
    private static final byte[] KEY = {1, 0};
    private static final byte[] OTHER_KEY = {1, 1};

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
    void aKeyIsFoundOnlyByItsWholeName() {
        String user = vaults.add();
        UUID record = UUID.randomUUID();
        DataKeyName name = new DataKeyName("value_set", record, ContentPart.VALUES, 2);
        add(user, name);

        LockedDataKey found =
                vaults.with(user, (tx, vault) -> DAO.one(tx, vault, name)).orElseThrow();
        assertEquals(name, found.name());
        assertEquals(1, found.epoch());
        assertArrayEquals(KEY, found.lockedKey());
        for (DataKeyName other :
                List.of(
                        new DataKeyName("upload", record, ContentPart.VALUES, 2),
                        new DataKeyName("value_set", UUID.randomUUID(), ContentPart.VALUES, 2),
                        new DataKeyName("value_set", record, ContentPart.CONTENT, 2),
                        new DataKeyName("value_set", record, ContentPart.VALUES, 1))) {
            assertFalse(exists(user, other), other::toString);
            assertFalse(vaults.holds(user, (tx, vault) -> DAO.delete(tx, vault, other)));
        }

        assertTrue(vaults.holds(user, (tx, vault) -> DAO.delete(tx, vault, name)));
        assertFalse(exists(user, name));
    }

    @Test
    void allKeysOfARecordGoAndNoOtherOne() {
        String user = vaults.add();
        String other = vaults.add();
        UUID record = UUID.randomUUID();
        List<DataKeyName> gone =
                List.of(
                        new DataKeyName("value_set", record, ContentPart.VALUES, 1),
                        new DataKeyName("value_set", record, ContentPart.VALUES, 2),
                        new DataKeyName("value_set", record, ContentPart.CONTENT, 1));
        DataKeyName otherType = new DataKeyName("document", record, ContentPart.CONTENT, 1);
        DataKeyName otherRecord = upload();
        gone.forEach(name -> add(user, name));
        add(user, otherType);
        add(user, otherRecord);
        add(other, gone.getFirst());

        vaults.with(
                user,
                (tx, vault) -> {
                    DAO.deleteAll(tx, vault, List.of(new RecordName("value_set", record)));
                    return record;
                });

        gone.forEach(name -> assertFalse(exists(user, name), name::toString));
        assertTrue(exists(user, otherType));
        assertTrue(exists(user, otherRecord));
        assertTrue(exists(other, gone.getFirst()));
    }

    /** User B holds the proof of the vault of A, which no code can really do. */
    @Test
    void theVaultOfAnotherUserIsRefused() {
        String a = vaults.add();
        String b = vaults.add();
        DataKeyName name = upload();
        add(a, name);
        VaultRef vaultOfA = vaults.load(a);

        assertRefused(ErrorCode.INTERNAL_ERROR, b, vaultOfA, upload());
        assertTrue(vaults.asUser(b, tx -> DAO.one(tx, vaultOfA, name)).isEmpty());
        assertFalse(vaults.holds(b, vaultOfA, (tx, vault) -> DAO.delete(tx, vault, name)));
        assertTrue(exists(a, name));
    }

    @Test
    void anOldEpochIsRefusedAndASecondTryWithTheNewOneIsGood() {
        String user = vaults.add();
        VaultRef old = vaults.load(user);
        vaults.asUser(user, TestVaults::raiseEpoch);
        DataKeyName name = upload();

        assertRefused(ErrorCode.KEY_CHANGE_RUNNING, user, old, name);

        AtomicInteger runs = new AtomicInteger();
        vaults.asUser(
                user,
                tx -> {
                    VaultRef vault = runs.getAndIncrement() == 0 ? old : TestVaults.mine(tx);
                    DAO.add(tx, vault, name, KEY);
                    return vault;
                });
        assertEquals(2, runs.get());
        assertTrue(exists(user, name));
    }

    @Test
    void theKeysOfTheOldEpochAreLockedAgainInParts() {
        String user = vaults.add();
        List<DataKeyName> names = List.of(upload(), upload(), upload());
        names.forEach(name -> add(user, name));
        assertEquals(0L, vaults.with(user, DAO::countOld));
        vaults.asUser(user, TestVaults::raiseEpoch);
        add(user, upload());

        assertEquals(3L, vaults.with(user, DAO::countOld));
        assertEquals(2, lockAgain(user, 2));
        assertEquals(1L, vaults.with(user, DAO::countOld));
        assertEquals(1, lockAgain(user, 2));
        assertEquals(0, lockAgain(user, 2));

        for (DataKeyName name : names) {
            LockedDataKey key =
                    vaults.with(user, (tx, vault) -> DAO.one(tx, vault, name)).orElseThrow();
            assertEquals(2, key.epoch());
            assertArrayEquals(OTHER_KEY, key.lockedKey());
        }
    }

    @Test
    void aBatchWithAKeyThatIsGoneChangesNothing() {
        String user = vaults.add();
        DataKeyName name = upload();
        add(user, name);
        vaults.asUser(user, TestVaults::raiseEpoch);
        LockedDataKey gone = new LockedDataKey(UUID.randomUUID(), upload(), 1, OTHER_KEY);

        assertThrows(
                IllegalStateException.class,
                () ->
                        vaults.with(
                                user,
                                (tx, vault) -> {
                                    LockedDataKey key = DAO.lockOld(tx, vault, 1).getFirst();
                                    DAO.lockAgain(tx, vault, List.of(key, gone));
                                    return key;
                                }));

        assertEquals(1L, vaults.with(user, DAO::countOld));
    }

    /** The rows that a round reads, and those that somebody looks at again. */
    @Test
    void rowsAreReadInPartsByTheirIds() {
        String user = vaults.add();
        String other = vaults.add();
        for (int row = 0; row < 3; row++) {
            add(user, upload());
        }
        add(other, upload());

        List<LockedDataKey> all =
                vaults.with(user, (tx, vault) -> DAO.ofNow(tx, vault, DataKeyDao.FIRST, 9));
        assertEquals(3, all.size());
        List<UUID> ids = all.stream().map(LockedDataKey::id).toList();
        assertEquals(ids.subList(0, 2), idsAfter(user, DataKeyDao.FIRST, 2));
        assertEquals(ids.subList(2, 3), idsAfter(user, ids.get(1), 2));
        assertEquals(List.of(), idsAfter(user, ids.get(2), 2));

        assertEquals(ids, idsOf(vaults.with(user, (tx, vault) -> DAO.lockThese(tx, vault, ids))));
        assertEquals(List.of(), vaults.with(other, (tx, vault) -> DAO.lockThese(tx, vault, ids)));
        assertEquals(
                List.of(), vaults.with(user, (tx, vault) -> DAO.lockThese(tx, vault, List.of())));

        vaults.asUser(user, TestVaults::raiseEpoch);
        assertEquals(List.of(), idsAfter(user, DataKeyDao.FIRST, 9));
        assertEquals(
                ids.subList(1, 3),
                idsOf(vaults.with(user, (tx, vault) -> DAO.lockOthers(tx, vault, ids.get(0), 9))));
    }

    private static List<UUID> idsAfter(String user, UUID after, int most) {
        return idsOf(vaults.with(user, (tx, vault) -> DAO.ofNow(tx, vault, after, most)));
    }

    private static List<UUID> idsOf(List<LockedDataKey> rows) {
        return rows.stream().map(LockedDataKey::id).toList();
    }

    private static int lockAgain(String user, int most) {
        return vaults.with(
                user,
                (tx, vault) -> {
                    List<LockedDataKey> keys =
                            DAO.lockOld(tx, vault, most).stream()
                                    .map(key ->
                                            new LockedDataKey(
                                                    key.id(), key.name(), key.epoch(), OTHER_KEY))
                                    .toList();
                    DAO.lockAgain(tx, vault, keys);
                    return keys.size();
                });
    }

    private static DataKeyName upload() {
        return new DataKeyName("upload", UUID.randomUUID(), ContentPart.CONTENT, 1);
    }

    private static void add(String user, DataKeyName name) {
        vaults.with(
                user,
                (tx, vault) -> {
                    DAO.add(tx, vault, name, KEY);
                    return name;
                });
    }

    private static boolean exists(String user, DataKeyName name) {
        return vaults.with(user, (tx, vault) -> DAO.one(tx, vault, name)).isPresent();
    }

    private static void assertRefused(
            ErrorCode code, String user, VaultRef vault, DataKeyName name) {
        Refusal refusal =
                assertThrows(
                        Refusal.class,
                        () ->
                                vaults.asUser(
                                        user,
                                        tx -> {
                                            DAO.add(tx, vault, name, KEY);
                                            return name;
                                        }));
        assertEquals(code, refusal.code());
    }
}
