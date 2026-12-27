package docvault.service.document.dao;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.ContentPart;
import docvault.service.db.Work;
import docvault.service.document.DocumentId;
import docvault.service.document.LockedDocument;
import docvault.service.document.UploadId;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.TwoTransactions;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.PageParams;
import docvault.service.web.Refusal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/**
 * T-ISO-06 for a DAO: no document of another user, and none for an upload of another vault. Also
 * the versions of a document with their keys.
 */
@Covers("NFR-12")
class DocumentDaoTest {

    private static final DocumentDao DAO = new DocumentDao();
    private static final UploadDao UPLOADS = new UploadDao();
    private static final DataKeyDao KEYS = new DataKeyDao();
    private static final byte[] CONTENT = {1, 0};
    private static final byte[] NEXT_CONTENT = {1, 1};
    private static final byte[] KEY = {1, 2};
    private static final byte[] NEXT_KEY = {1, 3};
    private static final DocumentId BEFORE_ALL = new DocumentId(new UUID(0, 0));

    private static TestVaults vaults;
    private static TwoTransactions two;

    private String user;
    private UploadId upload;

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
    void addUpload() {
        user = vaults.add();
        upload = addUpload(user);
    }

    @Test
    void aDocumentComesBackWithTheKeyOfItsVersion() {
        DocumentId id = addWithKey(user, upload);
        assertDocument(id, 1, CONTENT, KEY);

        // The old key is still there, as for a moment in the transaction of an update.
        update(user, id, 1);
        addKey(user, id, 2, NEXT_KEY);
        assertDocument(id, 2, NEXT_CONTENT, NEXT_KEY);
    }

    @Test
    void anOldVersionIsAConflictAndAnUnknownIdIsNotFound() {
        DocumentId id = addWithKey(user, upload);
        update(user, id, 1);
        addKey(user, id, 2, NEXT_KEY);

        for (int version : new int[] {0, 1, 3}) {
            assertRefused(ErrorCode.VERSION_CONFLICT, () -> update(user, id, version));
        }
        assertRefused(ErrorCode.NOT_FOUND, () -> update(user, newId(), 1));

        assertDocument(id, 2, NEXT_CONTENT, NEXT_KEY);
    }

    /** Both have seen the version 1. The second one waits, and then its version is old. */
    @Test
    void ofTwoWritersAtTheSameTimeOneGetsAConflict() {
        DocumentId id = addWithKey(user, upload);
        addKey(user, id, 2, NEXT_KEY);

        ExecutionException fault =
                assertThrows(
                        ExecutionException.class,
                        () ->
                                two.secondWaits(
                                        user,
                                        (tx, vault) -> {
                                            DAO.update(tx, vault, id, 1, NEXT_CONTENT);
                                            return id;
                                        },
                                        (tx, vault) -> {
                                            DAO.update(tx, vault, id, 1, CONTENT);
                                            return true;
                                        }));

        Refusal refusal = (Refusal) fault.getCause();
        assertEquals(ErrorCode.VERSION_CONFLICT, refusal.code());
        assertDocument(id, 2, NEXT_CONTENT, NEXT_KEY);
    }

    @Test
    void theListHasOnlyTheDocumentsOfItsUploadInTheOrderOfTheirCreation() {
        assertEquals(List.of(), ofUpload(user, upload));
        DocumentId first = addWithKey(user, upload);
        addWithKey(user, addUpload(user));
        DocumentId second = addWithKey(user, upload);
        DocumentId third = addWithKey(user, upload);
        assertEquals(List.of(first, second, third), ofUpload(user, upload));

        assertTrue(delete(user, second));
        assertFalse(delete(user, second));

        assertEquals(Optional.empty(), one(user, second));
        assertEquals(List.of(first, third), ofUpload(user, upload));
    }

    @Test
    void theDocumentsGoWithTheirUpload() {
        DocumentId id = addWithKey(user, upload);

        assertTrue(vaults.holds(user, (tx, vault) -> UPLOADS.delete(tx, vault, upload)));

        assertEquals(Optional.empty(), one(user, id));
    }

    /** The user must not hear that the document does not exist, and a list must not stop. */
    @Test
    void aDocumentWithoutItsKeyIsStillThere() {
        DocumentId lost = newId();
        add(user, lost, upload);

        assertNull(one(user, lost).orElseThrow().record().lockedKey());
        assertEquals(List.of(lost), ofUpload(user, upload));
        assertEquals(List.of(lost), page(user, 0, 50));
    }

    /** Those of the first upload have the same time, so only their IDs give the order. */
    @Test
    void aPageHasTheNewestUploadFirstAndThenTheOrderOfTheIds() {
        List<DocumentId> old = List.of(addWithKey(user, upload), addWithKey(user, upload));
        DocumentId newest = addWithKey(user, addUpload(user));
        List<DocumentId> all = new ArrayList<>(List.of(newest));
        // The database compares the bytes of an ID, as its text does.
        old.stream().sorted(Comparator.comparing(id -> id.value().toString())).forEach(all::add);

        assertEquals(all, page(user, 0, 50));
        assertEquals(all.subList(0, 2), page(user, 0, 2));
        assertEquals(all.subList(2, 3), page(user, 2, 2));
        assertEquals(List.of(), page(user, 3, 2));
    }

    /** The marks of the copies read all documents in parts, and hold those that they change. */
    @Test
    void aWalkHasEachDocumentOnceInTheOrderOfTheIds() {
        // The database compares the bytes of an ID, as its text does.
        List<DocumentId> all =
                Stream.of(
                                addWithKey(user, upload),
                                addWithKey(user, addUpload(user)),
                                addWithKey(user, upload))
                        .sorted(Comparator.comparing(id -> id.value().toString()))
                        .toList();
        List<DocumentId> some = List.of(all.get(2), newId(), all.get(0));

        assertEquals(all.subList(0, 2), after(user, BEFORE_ALL, 2));
        assertEquals(all.subList(2, 3), after(user, all.get(1), 2));
        assertEquals(List.of(), after(user, all.get(2), 2));
        assertEquals(
                List.of(all.get(0), all.get(2)),
                vaults.with(user, (tx, vault) -> DAO.hold(tx, vault, some)));
    }

    @Test
    void theIdsAreTogetherByTheirUpload() {
        UploadId other = addUpload(user);
        DocumentId first = addWithKey(user, upload);
        DocumentId third = addWithKey(user, other);
        DocumentId second = addWithKey(user, upload);

        assertEquals(
                Map.of(
                        upload, List.of(first.value(), second.value()),
                        other, List.of(third.value())),
                vaults.with(user, DAO::idsByUpload));
        assertEquals(Map.of(), vaults.with(vaults.add(), DAO::idsByUpload));
    }

    /** User B holds the proof of the vault of A, which no code can really do. */
    @Test
    void theVaultOfAnotherUserIsRefused() {
        String b = vaults.add();
        DocumentId id = addWithKey(user, upload);
        VaultRef vaultOfA = vaults.load(user);

        assertTrue(vaults.asUser(b, tx -> DAO.one(tx, vaultOfA, id)).isEmpty());
        assertEquals(List.of(), vaults.asUser(b, tx -> DAO.ofUpload(tx, vaultOfA, upload)));
        assertEquals(
                List.of(), vaults.asUser(b, tx -> DAO.page(tx, vaultOfA, new PageParams(0, 50))));
        assertEquals(Map.of(), vaults.asUser(b, tx -> DAO.idsByUpload(tx, vaultOfA)));
        assertEquals(List.of(), vaults.asUser(b, tx -> DAO.after(tx, vaultOfA, BEFORE_ALL, 50)));
        assertEquals(List.of(), vaults.asUser(b, tx -> DAO.hold(tx, vaultOfA, List.of(id))));
        // Here the database hides nothing, so this is the condition of the statement.
        VaultRef vaultOfB = vaults.load(b);
        assertEquals(
                List.of(),
                vaults.asUser(user, tx -> DAO.page(tx, vaultOfB, new PageParams(0, 50))));
        assertEquals(Map.of(), vaults.asUser(user, tx -> DAO.idsByUpload(tx, vaultOfB)));
        assertEquals(
                List.of(), vaults.asUser(user, tx -> DAO.after(tx, vaultOfB, BEFORE_ALL, 50)));
        assertEquals(List.of(), vaults.asUser(user, tx -> DAO.hold(tx, vaultOfB, List.of(id))));
        Work<DocumentId> update =
                tx -> {
                    DAO.update(tx, vaultOfA, id, 1, NEXT_CONTENT);
                    return id;
                };
        assertRefused(ErrorCode.NOT_FOUND, () -> vaults.asUser(b, update));
        assertFalse(vaults.holds(b, vaultOfA, (tx, vault) -> DAO.delete(tx, vault, id)));
        Work<DocumentId> add =
                tx -> {
                    DAO.add(tx, vaultOfA, newId(), upload, CONTENT);
                    return id;
                };
        assertRefused(ErrorCode.INTERNAL_ERROR, () -> vaults.asUser(b, add));

        assertDocument(id, 1, CONTENT, KEY);
        assertEquals(List.of(id), ofUpload(user, upload));
    }

    /** The IDs are right, but the vault is the own one. */
    @Test
    void aDocumentOfAnotherVaultIsNotFound() {
        String b = vaults.add();
        DocumentId id = addWithKey(user, upload);

        assertEquals(Optional.empty(), one(b, id));
        assertEquals(List.of(), ofUpload(b, upload));
        assertEquals(List.of(), page(b, 0, 50));
        assertEquals(List.of(), after(b, BEFORE_ALL, 50));
        assertEquals(List.of(), vaults.with(b, (tx, vault) -> DAO.hold(tx, vault, List.of(id))));
        assertRefused(ErrorCode.NOT_FOUND, () -> update(b, id, 1));
        assertFalse(delete(b, id));

        assertDocument(id, 1, CONTENT, KEY);
    }

    @Test
    void aDocumentOfAnUploadInAnotherVaultIsRefused() {
        String b = vaults.add();
        DocumentId id = newId();

        assertRefused(ErrorCode.INTERNAL_ERROR, () -> add(b, id, upload));

        assertEquals(Optional.empty(), one(b, id));
        assertEquals(List.of(), ofUpload(user, upload));
    }

    private static UploadId addUpload(String sub) {
        UploadId id = new UploadId(UUID.randomUUID());
        vaults.with(
                sub,
                (tx, vault) -> {
                    UPLOADS.add(tx, vault, id, CONTENT);
                    return id;
                });
        return id;
    }

    private static DocumentId newId() {
        return new DocumentId(UUID.randomUUID());
    }

    private static void add(String sub, DocumentId id, UploadId upload) {
        vaults.with(
                sub,
                (tx, vault) -> {
                    DAO.add(tx, vault, id, upload, CONTENT);
                    return id;
                });
    }

    private static DocumentId addWithKey(String sub, UploadId upload) {
        DocumentId id = newId();
        add(sub, id, upload);
        addKey(sub, id, 1, KEY);
        return id;
    }

    private static void addKey(String sub, DocumentId id, int version, byte[] key) {
        DataKeyName name = new DataKeyName("document", id.value(), ContentPart.CONTENT, version);
        vaults.with(
                sub,
                (tx, vault) -> {
                    KEYS.add(tx, vault, name, key);
                    return id;
                });
    }

    private static Optional<LockedDocument> one(String sub, DocumentId id) {
        return vaults.with(sub, (tx, vault) -> DAO.one(tx, vault, id));
    }

    private static List<DocumentId> ofUpload(String sub, UploadId id) {
        return vaults.with(sub, (tx, vault) -> DAO.ofUpload(tx, vault, id)).stream()
                .map(found -> new DocumentId(found.record().id()))
                .toList();
    }

    private static List<DocumentId> page(String sub, int offset, int limit) {
        PageParams params = new PageParams(offset, limit);
        return vaults.with(sub, (tx, vault) -> DAO.page(tx, vault, params)).stream()
                .map(found -> new DocumentId(found.record().id()))
                .toList();
    }

    private static List<DocumentId> after(String sub, DocumentId last, int most) {
        return vaults.with(sub, (tx, vault) -> DAO.after(tx, vault, last, most)).stream()
                .map(found -> new DocumentId(found.record().id()))
                .toList();
    }

    private static void update(String sub, DocumentId id, int version) {
        vaults.with(
                sub,
                (tx, vault) -> {
                    DAO.update(tx, vault, id, version, NEXT_CONTENT);
                    return id;
                });
    }

    private static boolean delete(String sub, DocumentId id) {
        return vaults.holds(sub, (tx, vault) -> DAO.delete(tx, vault, id));
    }

    private static void assertRefused(ErrorCode code, Executable call) {
        assertEquals(code, assertThrows(Refusal.class, call).code());
    }

    private void assertDocument(DocumentId id, int version, byte[] content, byte[] key) {
        LockedDocument found = one(user, id).orElseThrow();
        LockedRecord record = found.record();
        assertEquals(upload, found.uploadId());
        assertEquals(id.value(), record.id());
        assertEquals(version, record.version());
        assertArrayEquals(content, record.lockedContent());
        assertArrayEquals(key, record.lockedKey());
        assertEquals(1, record.keyEpoch());
    }
}
