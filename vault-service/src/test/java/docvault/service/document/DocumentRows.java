package docvault.service.document;

import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.document.UploadContentV1.MediaType;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.storage.ObjectId;
import docvault.service.storage.ObjectStore;
import docvault.service.storage.StoredFiles;
import docvault.service.vault.TestKeys;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Documents of an open vault that the service can open, without a file in S3. */
public final class DocumentRows {

    /** A document and its upload. */
    public record Ids(UUID upload, UUID document) {}

    static final String NAME = "TEST-letter";

    private static final String STORED =
            """
            SELECT d::text AS line FROM vault.document d
            UNION ALL
            SELECT k::text FROM vault.data_key k WHERE k.record_type = 'document'
             ORDER BY line
            """;

    private DocumentRows() {}

    /** Each document of this user and each of its data keys, as the database has them. */
    public static List<String> stored(Tx tx) {
        return tx.list(STORED, Binder.NONE, row -> row.getString(1));
    }

    /** A stored upload with one document, for the user of this transaction. */
    public static Ids add(Tx tx) {
        return add(tx, NAME, ReadingState.STORED);
    }

    static Ids add(Tx tx, String name, ReadingState state) {
        UUID upload = addUpload(tx, name, state);
        return new Ids(upload, addDocument(tx, upload, wholeFile(upload, name)));
    }

    /** The same with its file. The content is {@link UploadRows#CONTENT}. */
    public static Ids addWithFile(Tx tx, ObjectStore store) {
        return addWithFile(tx, store, ReadingState.STORED);
    }

    /** The file is in S3 also when the scan has blocked it. */
    public static Ids addWithFile(Tx tx, ObjectStore store, ReadingState state) {
        VaultRef vault = TestVaults.mine(tx);
        UUID upload = UUID.randomUUID();
        ObjectId file = StoredFiles.add(tx, vault, store, upload, UploadRows.content());
        addUpload(tx, upload, NAME, state, Optional.of(file.value()));
        return new Ids(upload, addDocument(tx, upload, wholeFile(upload, NAME)));
    }

    static UUID addUpload(Tx tx, String name, ReadingState state) {
        UUID id = UUID.randomUUID();
        addUpload(tx, id, name, state, Optional.empty());
        return id;
    }

    private static void addUpload(
            Tx tx, UUID id, String name, ReadingState state, Optional<UUID> file) {
        VaultRef vault = TestVaults.mine(tx);
        UploadContentV1 content =
                new UploadContentV1(
                        name + ".pdf",
                        MediaType.PDF,
                        UploadRows.CONTENT.length(),
                        Optional.empty(),
                        file,
                        state,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        List.of());
        byte[] locked = TestKeys.lockNew(tx, vault, new UploadFormat(), id, content);
        new UploadDao().add(tx, vault, new UploadId(id), locked);
    }

    static UUID addDocument(Tx tx, UUID upload, DocumentContentV1 content) {
        VaultRef vault = TestVaults.mine(tx);
        UUID id = UUID.randomUUID();
        byte[] locked = TestKeys.lockNew(tx, vault, new DocumentFormat(), id, content);
        new DocumentDao().add(tx, vault, new DocumentId(id), new UploadId(upload), locked);
        return id;
    }

    static DocumentContentV1 wholeFile(UUID upload, String name) {
        return new DocumentContentV1(
                upload,
                Optional.empty(),
                Optional.empty(),
                name,
                false,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }
}
