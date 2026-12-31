package docvault.service.document.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.document.DocumentId;
import docvault.service.document.LockedPaper;
import docvault.service.document.UploadId;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * T-ISO-06 for a DAO: the marks of the copies read and hold no document of another user
 * (docs/spec/05, section 11.3).
 */
@Covers("NFR-12")
class CopyMarkDaoTest {

    private static final CopyMarkDao DAO = new CopyMarkDao();
    private static final DocumentDao DOCUMENTS = new DocumentDao();
    private static final UploadDao UPLOADS = new UploadDao();
    private static final byte[] CONTENT = {1, 0};
    private static final DocumentId BEFORE_ALL = new DocumentId(new UUID(0, 0));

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
    void aWalkHasEachDocumentOnceInTheOrderOfTheIds() {
        String user = vaults.add();
        UploadId upload = addUpload(user);
        List<DocumentId> all = new ArrayList<>();
        all.add(add(user, upload));
        all.add(add(user, addUpload(user)));
        all.add(add(user, upload));
        // The database compares the bytes of an ID, as its text does.
        all.sort(Comparator.comparing(id -> id.value().toString()));
        List<DocumentId> some = List.of(all.get(2), new DocumentId(UUID.randomUUID()), all.get(0));

        assertEquals(all.subList(0, 2), after(user, BEFORE_ALL, 2));
        assertEquals(all.subList(2, 3), after(user, all.get(1), 2));
        assertEquals(List.of(), after(user, all.get(2), 2));
        assertEquals(List.of(all.get(0), all.get(2)), some(user, some));
        assertEquals(
                List.of(all.get(0), all.get(2)),
                vaults.with(user, (tx, vault) -> DAO.hold(tx, vault, some)));
    }

    @Test
    void nobodyReadsOrHoldsTheDocumentsOfAnotherUser() {
        String a = vaults.add();
        String b = vaults.add();
        DocumentId id = add(a, addUpload(a));
        VaultRef vaultOfA = vaults.load(a);
        VaultRef vaultOfB = vaults.load(b);

        // User B holds the proof of the vault of A, which no code can really do.
        assertEquals(List.of(), vaults.asUser(b, tx -> DAO.after(tx, vaultOfA, BEFORE_ALL, 50)));
        assertEquals(List.of(), vaults.asUser(b, tx -> DAO.some(tx, vaultOfA, List.of(id))));
        assertEquals(List.of(), vaults.asUser(b, tx -> DAO.hold(tx, vaultOfA, List.of(id))));
        // Here the database hides nothing, so this is the condition of the statement.
        assertEquals(List.of(), vaults.asUser(a, tx -> DAO.after(tx, vaultOfB, BEFORE_ALL, 50)));
        assertEquals(List.of(), vaults.asUser(a, tx -> DAO.some(tx, vaultOfB, List.of(id))));
        assertEquals(List.of(), vaults.asUser(a, tx -> DAO.hold(tx, vaultOfB, List.of(id))));
        // The IDs are right, but the vault is the own one.
        assertEquals(List.of(), after(b, BEFORE_ALL, 50));
        assertEquals(List.of(), some(b, List.of(id)));
        assertEquals(List.of(), vaults.with(b, (tx, vault) -> DAO.hold(tx, vault, List.of(id))));

        assertEquals(List.of(id), after(a, BEFORE_ALL, 50));
        assertEquals(List.of(id), some(a, List.of(id)));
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

    private static DocumentId add(String sub, UploadId upload) {
        DocumentId id = new DocumentId(UUID.randomUUID());
        vaults.with(
                sub,
                (tx, vault) -> {
                    DOCUMENTS.add(tx, vault, id, upload, CONTENT);
                    return id;
                });
        return id;
    }

    private static List<DocumentId> after(String sub, DocumentId last, int most) {
        return idsOf(vaults.with(sub, (tx, vault) -> DAO.after(tx, vault, last, most)));
    }

    /** In the order of the IDs, because the DAO promises none. */
    private static List<DocumentId> some(String sub, List<DocumentId> ids) {
        List<DocumentId> found =
                new ArrayList<>(idsOf(vaults.with(sub, (tx, vault) -> DAO.some(tx, vault, ids))));
        found.sort(Comparator.comparing(id -> id.value().toString()));
        return found;
    }

    private static List<DocumentId> idsOf(List<LockedPaper> papers) {
        List<DocumentId> ids = new ArrayList<>();
        papers.forEach(paper -> ids.add(new DocumentId(paper.record().id())));
        return ids;
    }
}
