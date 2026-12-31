package docvault.service.document;

import docvault.service.db.Tx;
import docvault.service.storage.ObjectName;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Uploads that were read, as raw rows: each document, the upload and its file have a data key. The
 * bytes in the locked columns are no content.
 */
public final class TestUploads {

    /** One upload with its file. */
    public record Rows(UploadId upload, List<DocumentId> documents, UUID file, ObjectName name) {}

    private static final String UPLOAD =
            "INSERT INTO vault.upload (vault_id, id, locked_content) VALUES (?, ?, '\\x01')";

    private static final String DOCUMENT =
            "INSERT INTO vault.document (vault_id, id, upload_id, locked_content)"
                    + " VALUES (?, ?, ?, '\\x01')";

    private static final String KEY =
            "INSERT INTO vault.data_key"
                    + " (id, vault_id, record_id, record_type, part, version, epoch, locked_key)"
                    + " VALUES (gen_random_uuid(), ?, ?, ?, 'content', ?, ?, '\\x01')";

    private static final String FILE =
            """
            INSERT INTO vault.stored_object
              (vault_id, id, object_name, owner_id, owner_type, kind, padded_bytes, state,
               created_at, stored_at)
            VALUES (?, ?, ?, ?, 'upload', 'UPLOAD_FILE', 256, ?,
                    now() - make_interval(mins => ?), CASE WHEN ? = 'STORED' THEN now() END)
            """;

    private static final String VALUES =
            "INSERT INTO vault.value_set (vault_id, id, document_id, version, locked_content)"
                    + " VALUES (?, ?, ?, ?, '\\x01')";

    /** Uploads, documents, data keys and files of this user, and how many files are marked. */
    private static final String COUNTS =
            """
            SELECT concat_ws(' ', (SELECT count(*) FROM vault.upload),
                             (SELECT count(*) FROM vault.document),
                             (SELECT count(*) FROM vault.data_key),
                             (SELECT count(*) FROM vault.stored_object),
                             (SELECT count(*) FROM vault.stored_object
                               WHERE state = 'DELETE_PENDING' AND delete_after <= now()))
            """;

    private TestUploads() {}

    /** A complete upload with so many documents. The user has no other key before. */
    public static Rows add(TestVaults users, String user, int documents) {
        List<DocumentId> ids =
                Stream.generate(() -> new DocumentId(UUID.randomUUID())).limit(documents).toList();
        Rows rows =
                new Rows(
                        new UploadId(UUID.randomUUID()),
                        ids,
                        UUID.randomUUID(),
                        ObjectName.random());
        return addAgain(users, user, rows);
    }

    /** The same rows with their old IDs, as an older backup brings them back. */
    public static Rows addAgain(TestVaults users, String user, Rows rows) {
        return users.with(
                user,
                (tx, vault) -> {
                    addUpload(tx, vault, rows.upload());
                    for (DocumentId id : rows.documents()) {
                        addDocument(tx, vault, rows.upload(), id);
                    }
                    addFile(tx, vault, rows, "STORED", 0);
                    addKey(tx, vault, "stored_object", rows.file(), 1);
                    return rows;
                });
    }

    /** An upload in RECEIVING whose file is on its way since so many minutes. */
    public static Rows addUnfinished(TestVaults users, String user, int minutes) {
        Rows rows =
                new Rows(
                        new UploadId(UUID.randomUUID()),
                        List.of(),
                        UUID.randomUUID(),
                        ObjectName.random());
        return users.with(
                user,
                (tx, vault) -> {
                    addUpload(tx, vault, rows.upload());
                    addFile(tx, vault, rows, "WRITING", minutes);
                    return rows;
                });
    }

    public static void addDocument(Tx tx, VaultRef vault, UploadId upload, DocumentId id) {
        tx.update(
                DOCUMENT,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, id.value());
                    statement.setObject(3, upload.value());
                });
        addKey(tx, vault, "document", id.value(), 1);
        // The key of an older version. No part of the service leaves one, but a deletion takes it.
        addKey(tx, vault, "document", id.value(), 2);
    }

    /** The next version of the values of each document of this upload. */
    public static void addValues(TestVaults users, String user, Rows rows, int version) {
        users.with(
                user,
                (tx, vault) -> {
                    for (DocumentId document : rows.documents()) {
                        UUID id = UUID.randomUUID();
                        tx.update(
                                VALUES,
                                statement -> {
                                    statement.setObject(1, vault.id().value());
                                    statement.setObject(2, id);
                                    statement.setObject(3, document.value());
                                    statement.setInt(4, version);
                                });
                        addKey(tx, vault, "value_set", id, version);
                    }
                    return rows;
                });
    }

    private static void addUpload(Tx tx, VaultRef vault, UploadId id) {
        tx.update(
                UPLOAD,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, id.value());
                });
        addKey(tx, vault, "upload", id.value(), 1);
    }

    private static void addFile(Tx tx, VaultRef vault, Rows rows, String state, int minutes) {
        tx.update(
                FILE,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, rows.file());
                    statement.setObject(3, rows.name().value());
                    statement.setObject(4, rows.upload().value());
                    statement.setString(5, state);
                    statement.setInt(6, minutes);
                    statement.setString(7, state);
                });
    }

    private static void addKey(Tx tx, VaultRef vault, String type, UUID record, int version) {
        tx.update(
                KEY,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, record);
                    statement.setString(3, type);
                    statement.setInt(4, version);
                    statement.setInt(5, vault.epoch());
                });
    }

    /** "uploads documents keys files marked" of this user. */
    public static String counts(TestVaults users, String user) {
        return users.asUser(
                user, tx -> tx.one(COUNTS, statement -> {}, row -> row.getString(1)).orElseThrow());
    }
}
