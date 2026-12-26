package docvault.service.storage;

import static docvault.service.storage.TestFiles.assertRefused;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.SessionRows;
import docvault.service.db.Tx;
import docvault.service.session.TestMemory;
import docvault.service.storage.TestFiles.Owner;
import docvault.service.vault.dao.TestVaults;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * What can happen while the content of a file is on its way (docs/spec/02, section 12.2). Each step
 * runs in the middle of the content, so between the first and the last transaction.
 */
@Covers({"FR-21", "NFR-02"})
class StoredObjectRaceTest {

    private static final List<String> GIVEN_UP = List.of("DELETE_PENDING t");
    private static final long SIZE = 100_000;

    private static final String TAKE =
            "UPDATE vault.stored_object SET state = 'DELETE_PENDING', delete_after = now()"
                    + " WHERE owner_id = ?";

    private final TestFiles test = new TestFiles();
    private final TestMemory memory = test.memory;

    @AfterEach
    void close() {
        test.close();
    }

    /** A transaction inside of another one is refused, so this fails when one is open. */
    @Test
    void noTransactionIsOpen() {
        Owner owner = test.owner();
        AtomicInteger steps = new AtomicInteger();
        InputStream content =
                TestFiles.during(
                        SIZE,
                        () -> {
                            assertEquals(List.of("WRITING"), test.rows(owner));
                            steps.incrementAndGet();
                        });

        test.write(owner, SIZE, content, TestFiles.NOTHING);

        assertEquals(1, steps.get());
        assertEquals(List.of("STORED key 1"), test.rows(owner));
    }

    /** The key is overwritten at once, so the lock does not wait for the content. */
    @Test
    void aLockRefusesTheFile() {
        Owner owner = test.owner();
        String vault = owner.vault().id().value().toString();
        AtomicInteger works = new AtomicInteger();
        InputStream content =
                TestFiles.during(
                        SIZE,
                        () -> {
                            memory.deleteSessions(owner.vault());
                            assertRefused(ErrorCode.VAULT_LOCKED, () -> test.write(owner, 1));
                            assertEquals("opened " + vault, memory.event());
                            assertEquals("closed " + vault, memory.event());
                        });

        assertRefused(
                ErrorCode.VAULT_LOCKED,
                () ->
                        test.write(
                                owner,
                                SIZE,
                                content,
                                (tx, ref, open, file) -> works.incrementAndGet()));

        assertEquals(0, works.get());
        assertEquals(GIVEN_UP, test.rows(owner));
    }

    /** Another browser of the user keeps the vault open. */
    @Test
    void theEndOfItsOwnSessionRefusesTheFile() {
        Owner owner = test.owner();
        InputStream content =
                TestFiles.during(
                        SIZE,
                        () -> {
                            memory.endSessions(owner.vault());
                            memory.addSession(memory.userOf(owner.vault()), TestMemory.IDLE);
                        });

        assertRefused(
                ErrorCode.VAULT_LOCKED, () -> test.write(owner, SIZE, content, TestFiles.NOTHING));

        assertTrue(memory.isOpen(owner.vault().id()));
        assertEquals(GIVEN_UP, test.rows(owner));
    }

    /** The session goes on, and the vault is open with its new key. */
    @Test
    void afterAKeyChangeTheDataKeyIsLockedWithTheNewVaultKey() throws IOException {
        Owner owner = test.owner();
        InputStream content =
                TestFiles.during(
                        SIZE,
                        () -> {
                            changeKey(owner);
                            memory.open(memory.userOf(owner.vault()));
                        });

        ObjectId id = test.write(owner, SIZE, content, TestFiles.NOTHING);

        assertEquals(List.of("STORED key 2"), test.rows(owner));
        assertArrayEquals(new TestText(SIZE).readAllBytes(), test.read(owner, id));
    }

    @Test
    void withOnlyTheOldVaultKeyTheFileIsRefused() {
        Owner owner = test.owner();
        InputStream content = TestFiles.during(SIZE, () -> changeKey(owner));

        assertRefused(
                ErrorCode.VAULT_LOCKED, () -> test.write(owner, SIZE, content, TestFiles.NOTHING));

        assertEquals(GIVEN_UP, test.rows(owner));
    }

    private void changeKey(Owner owner) {
        memory.users.asUser(memory.userOf(owner.vault()), TestVaults::raiseEpoch);
        // The key change will need this right. Today the service has none.
        SessionRows.set(memory.userOf(owner.vault()), "epoch = 2");
    }

    /** The purge can have deleted the file, so the row must not become complete. */
    @Test
    void aFileThatThePurgeTookIsRefused() {
        Owner owner = test.owner();
        InputStream content =
                TestFiles.during(SIZE, () -> memory.sql().asWorker(tx -> take(tx, owner)));

        assertRefused(
                ErrorCode.SERVICE_UNAVAILABLE,
                () -> test.write(owner, SIZE, content, TestFiles.NOTHING));

        assertEquals(GIVEN_UP, test.rows(owner));
    }

    private static int take(Tx tx, Owner owner) {
        return tx.update(TAKE, statement -> statement.setObject(1, owner.record()));
    }

    /** Both have an own file and an own name. The record decides, and here the first end wins. */
    @Test
    void twoTriesForOneRecordNeverShareAFile() throws IOException {
        Owner owner = test.owner();
        ObjectId[] winner = new ObjectId[1];
        OwnerWork onlyOne =
                (tx, ref, vault, file) -> {
                    if (TestFiles.complete(tx, owner) > 1) {
                        throw new Refusal(ErrorCode.STATE_CONFLICT);
                    }
                };
        InputStream content =
                TestFiles.during(
                        SIZE, () -> winner[0] = test.write(owner, 300, new TestText(300), onlyOne));

        assertRefused(ErrorCode.STATE_CONFLICT, () -> test.write(owner, SIZE, content, onlyOne));

        assertEquals(List.of("DELETE_PENDING t", "STORED key 1"), test.rows(owner));
        assertArrayEquals(new TestText(300).readAllBytes(), test.read(owner, winner[0]));
        assertEquals(2, test.store.files.size());
    }
}
