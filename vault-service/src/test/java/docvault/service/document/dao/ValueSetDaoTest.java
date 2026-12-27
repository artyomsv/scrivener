package docvault.service.document.dao;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.crypto.ContentPart;
import docvault.service.db.ChangeKind;
import docvault.service.db.ChangeSink;
import docvault.service.db.OneConnection;
import docvault.service.db.RecordChange;
import docvault.service.db.Tx;
import docvault.service.document.DocumentId;
import docvault.service.document.LockedValueSet;
import docvault.service.document.UploadId;
import docvault.service.document.ValueSetId;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.TwoTransactions;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** T-ISO-06 for a DAO: no values of another user. Also the versions with their keys. */
@Covers("NFR-12")
class ValueSetDaoTest {

    private static final ValueSetDao DAO = new ValueSetDao();
    private static final DocumentDao DOCUMENTS = new DocumentDao();
    private static final UploadDao UPLOADS = new UploadDao();
    private static final DataKeyDao KEYS = new DataKeyDao();

    private static TestVaults vaults;
    private static TwoTransactions two;

    private String user;
    private DocumentId document;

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
    void addUserWithADocument() {
        user = vaults.add();
        document = addDocument(user);
    }

    @Test
    void eachVersionComesBackWithItsKey() {
        assertEquals(Optional.empty(), newest(user, document));
        add(user, document, 1);
        add(user, document, 2);
        add(user, addDocument(user), 1);

        List<LockedValueSet> all = vaults.with(user, (tx, vault) -> DAO.all(tx, vault, document));

        assertEquals(2, all.size());
        assertVersion(2, all.getFirst());
        assertVersion(1, all.getLast());
        assertVersion(2, newest(user, document).orElseThrow());
    }

    /** The browser knows the values by their document, because no answer names their own ID. */
    @Test
    void theBrowsersHearTheDocumentAndTheVersion() {
        List<RecordChange> heard = new ArrayList<>();
        ChangeSink sink =
                new ChangeSink() {
                    @Override
                    public void add(String sub, List<RecordChange> changes) {
                        heard.addAll(changes);
                    }

                    @Override
                    public void lose(String sub) {
                        throw new IllegalStateException("nothing is lost here");
                    }
                };
        try (OneConnection connection = new OneConnection()) {
            connection.of(() -> user, sink).asUser(tx -> add(tx, TestVaults.mine(tx), document, 1));
        }

        assertEquals(List.of(new RecordChange(ChangeKind.VALUE_SET, document.value(), 1)), heard);
    }

    /** The second one saw no values, or a version that is not the newest one, or one of no row. */
    @Test
    void anotherVersionThanTheNextOneIsAConflict() {
        assertRefused(ErrorCode.VERSION_CONFLICT, () -> add(user, document, 2));
        add(user, document, 1);
        add(user, document, 2);

        for (int version : new int[] {0, 1, 2, 4}) {
            assertRefused(ErrorCode.VERSION_CONFLICT, () -> add(user, document, version));
        }

        assertVersion(2, newest(user, document).orElseThrow());
    }

    /** Both have seen the version 1. The second one waits for the first one. */
    @Test
    void ofTwoWritersAtTheSameTimeOneGetsAConflict() {
        add(user, document, 1);

        ExecutionException fault =
                assertThrows(
                        ExecutionException.class,
                        () ->
                                two.secondWaits(
                                        user,
                                        (tx, vault) -> add(tx, vault, document, 2),
                                        (tx, vault) -> add(tx, vault, document, 2)));

        assertEquals(ErrorCode.VERSION_CONFLICT, ((Refusal) fault.getCause()).code());
        assertVersion(2, newest(user, document).orElseThrow());
    }

    /** The answer is the same as for a document that was never there. */
    @Test
    void theDocumentCanGoWhileSomebodyWritesItsValues() {
        ExecutionException fault =
                assertThrows(
                        ExecutionException.class,
                        () ->
                                two.secondWaits(
                                        user,
                                        (tx, vault) -> DOCUMENTS.delete(tx, vault, document),
                                        (tx, vault) -> add(tx, vault, document, 1)));

        assertEquals(ErrorCode.NOT_FOUND, ((Refusal) fault.getCause()).code());
    }

    /** A lost key is a fault. The user must not hear that there are no values. */
    @Test
    void valuesWithoutTheirKeyAreAFault() {
        vaults.holds(
                user,
                (tx, vault) -> {
                    DAO.add(tx, vault, newId(), document, 1, content(1));
                    return true;
                });

        assertThrows(IllegalStateException.class, () -> newest(user, document));
    }

    /** User B holds the proof of the vault of A, which no code can really do. */
    @Test
    void theVaultOfAnotherUserIsRefused() {
        String b = vaults.add();
        add(user, document, 1);
        VaultRef vaultOfA = vaults.load(user);

        assertEquals(List.of(), vaults.asUser(b, tx -> DAO.all(tx, vaultOfA, document)));
        assertEquals(Optional.empty(), vaults.asUser(b, tx -> DAO.newest(tx, vaultOfA, document)));
        assertRefused(
                ErrorCode.NOT_FOUND,
                () -> vaults.holds(b, vaultOfA, (tx, vault) -> add(tx, vault, document, 2)));

        assertVersion(1, newest(user, document).orElseThrow());
    }

    /** The ID is right, but the vault is the own one. */
    @Test
    void theDocumentOfAnotherVaultIsNotFound() {
        String b = vaults.add();
        add(user, document, 1);

        assertEquals(Optional.empty(), newest(b, document));
        assertRefused(ErrorCode.NOT_FOUND, () -> add(b, document, 1));
        assertRefused(ErrorCode.NOT_FOUND, () -> add(b, document, 2));

        assertVersion(1, newest(user, document).orElseThrow());
    }

    private static DocumentId addDocument(String sub) {
        UploadId upload = new UploadId(UUID.randomUUID());
        DocumentId id = new DocumentId(UUID.randomUUID());
        return vaults.with(
                sub,
                (tx, vault) -> {
                    UPLOADS.add(tx, vault, upload, new byte[] {1});
                    DOCUMENTS.add(tx, vault, id, upload, new byte[] {1});
                    return id;
                });
    }

    private static ValueSetId newId() {
        return new ValueSetId(UUID.randomUUID());
    }

    private static void add(String sub, DocumentId document, int version) {
        vaults.holds(sub, (tx, vault) -> add(tx, vault, document, version));
    }

    private static boolean add(Tx tx, VaultRef vault, DocumentId document, int version) {
        ValueSetId id = newId();
        DAO.add(tx, vault, id, document, version, content(version));
        DataKeyName name = new DataKeyName("value_set", id.value(), ContentPart.VALUES, version);
        KEYS.add(tx, vault, name, key(version));
        return true;
    }

    private static byte[] content(int version) {
        return new byte[] {1, (byte) version};
    }

    private static byte[] key(int version) {
        return new byte[] {2, (byte) version};
    }

    private static Optional<LockedValueSet> newest(String sub, DocumentId document) {
        return vaults.with(sub, (tx, vault) -> DAO.newest(tx, vault, document));
    }

    private static void assertRefused(ErrorCode code, Executable call) {
        assertEquals(code, assertThrows(Refusal.class, call).code());
    }

    private void assertVersion(int version, LockedValueSet found) {
        LockedRecord record = found.record();
        assertEquals(document, found.documentId());
        assertEquals(version, record.version());
        assertArrayEquals(content(version), record.lockedContent());
        assertArrayEquals(key(version), record.lockedKey());
        assertEquals(1, record.keyEpoch());
    }
}
