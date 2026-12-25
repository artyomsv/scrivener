package docvault.service.storage;

import static docvault.service.storage.TestFiles.assertRefused;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.ContentPart;
import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.NotOpened;
import docvault.crypto.StreamNotOpened;
import docvault.crypto.Suite1;
import docvault.service.db.TestDatabase.Role;
import docvault.service.db.TestSql;
import docvault.service.period.PeriodId;
import docvault.service.period.dao.PeriodDao;
import docvault.service.session.VaultWork;
import docvault.service.storage.TestFiles.Owner;
import docvault.service.storage.dao.StoredObjectDao;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.io.IOException;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/**
 * T-ISO-07: wall 3 alone. Each step here gets past the policies and past the filter of the DAO, and
 * the check data still refuse the record. The same call opens it at its own place.
 */
@Covers("NFR-13")
class CopiedRecordTest {

    private static final Suite1 SUITE = new Suite1();
    private static final DataKeyDao KEYS = new DataKeyDao();
    private static final PeriodDao PERIODS = new PeriodDao();
    private static final byte[] CONTENT = {1, 9, 7, 0};

    /** The owner role is under the policies too, so they are off inside of this transaction. */
    private static final String MOVE =
            """
            BEGIN;
            ALTER TABLE vault.%1$s NO FORCE ROW LEVEL SECURITY;
            ALTER TABLE vault.data_key NO FORCE ROW LEVEL SECURITY;
            UPDATE vault.%1$s SET vault_id = '%3$s' WHERE id = '%2$s';
            UPDATE vault.data_key SET vault_id = '%3$s' WHERE record_id = '%2$s';
            ALTER TABLE vault.data_key FORCE ROW LEVEL SECURITY;
            ALTER TABLE vault.%1$s FORCE ROW LEVEL SECURITY;
            COMMIT
            """;

    /** Table, column, column of the ID, and the two IDs. */
    private static final String EXCHANGE =
            """
            UPDATE vault.%1$s one SET %2$s = other.%2$s FROM vault.%1$s other
             WHERE (one.%3$s = '%4$s' AND other.%3$s = '%5$s')
                OR (one.%3$s = '%5$s' AND other.%3$s = '%4$s')
            """;

    private final TestFiles test = new TestFiles();

    @AfterEach
    void close() {
        test.close();
    }

    @Test
    void aFileOfADoesNotOpenInTheVaultOfB() throws SQLException, IOException {
        Owner a = test.owner();
        Owner b = test.owner();
        ObjectId file = test.write(a, 300);
        assertRefused(ErrorCode.NOT_FOUND, () -> test.open(b, file));

        move("stored_object", file.value(), b);
        assertNotOpened(() -> test.open(b, file));

        move("stored_object", file.value(), a);
        assertArrayEquals(new TestText(300).readAllBytes(), test.read(a, file));
    }

    /** B even has the open data key, and locks it again for this file in the own vault. */
    @Test
    void theDataKeyAloneDoesNotOpenAFileOfAnotherVault() throws SQLException {
        Owner a = test.owner();
        Owner b = test.owner();
        ObjectId file = test.write(a, 300);
        DataKeyName name = StoredObjectDao.keyName(file);
        try (KeyBytes key =
                inVault(
                        a,
                        (tx, ref, open) ->
                                open.openDataKey(KEYS.one(tx, ref, name).orElseThrow()))) {
            move("stored_object", file.value(), b);
            inVault(
                    b,
                    (tx, ref, open) -> {
                        assertTrue(KEYS.delete(tx, ref, name));
                        KEYS.add(tx, ref, name, open.lockDataKey(name, key));
                        return name;
                    });
        }

        assertNotOpened(() -> test.open(b, file));
    }

    @Test
    void twoExchangedFilesOfOneVaultDoNotOpen() throws IOException {
        Owner owner = test.owner();
        ObjectId first = test.write(owner, 300);
        ObjectId second = test.write(owner, 300);
        List<ObjectName> names = List.copyOf(test.store.files.keySet());

        exchangeFiles(names);
        assertNotOpened(() -> test.open(owner, first));
        assertNotOpened(() -> test.open(owner, second));

        // Now each file has its own data key again, but at the place of the other one.
        exchange(owner, "data_key", "locked_key", "record_id", first.value(), second.value());
        assertNotOpened(() -> test.open(owner, first));
        assertNotOpened(() -> test.open(owner, second));

        exchangeFiles(names);
        exchange(owner, "data_key", "locked_key", "record_id", first.value(), second.value());
        assertArrayEquals(new TestText(300).readAllBytes(), test.read(owner, first));
    }

    @Test
    void aRecordOfADoesNotOpenInTheVaultOfB() throws SQLException {
        Owner a = test.owner();
        Owner b = test.owner();
        PeriodId period = addPeriod(a);

        move("period", period.value(), b);
        assertNotOpened(() -> openPeriod(b, period));

        move("period", period.value(), a);
        assertArrayEquals(CONTENT, openPeriod(a, period));
    }

    @Test
    void twoExchangedRecordsOfOneVaultDoNotOpen() {
        Owner owner = test.owner();
        PeriodId first = addPeriod(owner);
        PeriodId second = addPeriod(owner);

        exchange(owner, "period", "locked_content", "id", first.value(), second.value());
        assertNotOpened(() -> openPeriod(owner, first));

        exchange(owner, "data_key", "locked_key", "record_id", first.value(), second.value());
        assertNotOpened(() -> openPeriod(owner, first));

        exchange(owner, "period", "locked_content", "id", first.value(), second.value());
        exchange(owner, "data_key", "locked_key", "record_id", first.value(), second.value());
        assertArrayEquals(CONTENT, openPeriod(owner, first));
    }

    private static void move(String table, UUID record, Owner target) throws SQLException {
        TestSql.run(Role.MIGRATE, MOVE.formatted(table, record, target.vault().id().value()));
    }

    /** The app has the right to write these columns, so no wall before this one stops it. */
    private void exchange(
            Owner owner, String table, String column, String id, UUID first, UUID second) {
        test.memory.change(
                owner.vault(), EXCHANGE.formatted(table, column, id, first, second));
    }

    /** What somebody with the key of S3 can do. */
    private void exchangeFiles(List<ObjectName> names) {
        byte[] first = test.store.files.get(names.getFirst());
        test.store.files.put(names.getFirst(), test.store.files.get(names.getLast()));
        test.store.files.put(names.getLast(), first);
    }

    private <T> T inVault(Owner owner, VaultWork<T> work) {
        return test.memory.vaults.withVault(owner.vault().id(), owner.session(), work);
    }

    private PeriodId addPeriod(Owner owner) {
        PeriodId id = new PeriodId(UUID.randomUUID());
        DataKeyName name = keyName(id);
        return inVault(
                owner,
                (tx, ref, open) -> {
                    try (KeyBytes key = KeyBytes.random()) {
                        PERIODS.add(tx, ref, id, SUITE.lock(key, CONTENT, context(ref, name)));
                        KEYS.add(tx, ref, name, open.lockDataKey(name, key));
                    }
                    return id;
                });
    }

    private byte[] openPeriod(Owner owner, PeriodId id) {
        DataKeyName name = keyName(id);
        return inVault(
                owner,
                (tx, ref, open) -> {
                    LockedRecord record = PERIODS.one(tx, ref, id).orElseThrow();
                    try (KeyBytes key =
                            open.openDataKey(KEYS.one(tx, ref, name).orElseThrow())) {
                        return SUITE.open(key, record.lockedContent(), context(ref, name));
                    } catch (NotOpened e) {
                        Refusal refusal = new Refusal(ErrorCode.INTERNAL_ERROR);
                        refusal.initCause(e);
                        throw refusal;
                    }
                });
    }

    private static DataKeyName keyName(PeriodId id) {
        return new DataKeyName("period", id.value(), ContentPart.CONTENT, 1);
    }

    private static LockContext context(VaultRef vault, DataKeyName name) {
        return new LockContext.Content(
                vault.id().value(),
                name.recordType(),
                name.recordId(),
                name.part(),
                name.version());
    }

    /** The check data refuse it, and not an error on the way to them. */
    private static void assertNotOpened(Executable call) {
        Throwable cause = assertRefused(ErrorCode.INTERNAL_ERROR, call).getCause();
        assertTrue(
                cause instanceof NotOpened || cause instanceof StreamNotOpened,
                () -> "it was " + cause);
    }
}
