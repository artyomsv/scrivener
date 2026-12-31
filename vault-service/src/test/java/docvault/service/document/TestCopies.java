package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.document.DocumentContentV1.Duplicate;
import docvault.service.document.DocumentContentV1.Duplicate.Decision;
import docvault.service.document.DocumentContentV1.Duplicate.Kind;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.dao.DocumentDao;
import docvault.service.session.OpenVaults;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Made-up copies of a paper in the real records of one user, for the tests of their marks. */
final class TestCopies {

    /** Its version, its bytes and its data keys. A record that nobody wrote says the same again. */
    private static final String ROW_OF =
            """
            SELECT r.version || ' ' || md5(r.locked_content) || ' '
                   || coalesce((SELECT string_agg(k.version || ':' || k.epoch || ':'
                                                  || md5(k.locked_key), ' ' ORDER BY k.version)
                                  FROM vault.data_key k WHERE k.record_id = r.id), 'no key')
              FROM vault.
            """;

    private static final String DOCUMENTS = "SELECT id::text FROM vault.document";

    private final TestUsers users;
    private final String sub;
    private final OpenVaults vaults;
    private final LockedRecords records;
    private final DocumentDao documents = new DocumentDao();

    TestCopies(TestUsers users, String sub, OpenVaults vaults, LockedRecords records) {
        this.users = users;
        this.sub = sub;
        this.vaults = vaults;
        this.records = records;
    }

    /** The user said that it is the same paper. */
    static Duplicate sameFileAs(String first) {
        return mark(first, Decision.SAME);
    }

    static Duplicate mark(String first, Decision decision) {
        return new Duplicate(
                Kind.SAME_FILE,
                UUID.fromString(first),
                Optional.of(decision),
                Optional.of(Instant.EPOCH));
    }

    /** An upload in this state with one copy, in a transaction that the caller has. */
    static UUID copyOf(Tx tx, String first, ReadingState state) {
        UploadId upload = UploadRows.add(tx, state);
        return UploadRows.addDocument(tx, upload, Optional.of(sameFileAs(first)));
    }

    /** A document in an upload of its own. */
    String copyOf(String first, ReadingState state) {
        return users.asUser(sub, tx -> copyOf(tx, first, state)).toString();
    }

    UploadId upload(ReadingState state) {
        return users.asUser(sub, tx -> UploadRows.add(tx, state));
    }

    String addDocument(UploadId upload, Optional<Duplicate> mark) {
        return users.asUser(sub, tx -> UploadRows.addDocument(tx, upload, mark)).toString();
    }

    /** All documents of the user. */
    List<String> documents() {
        return users.asUser(sub, tx -> tx.list(DOCUMENTS, Binder.NONE, row -> row.getString(1)));
    }

    /** Its kind, its paper and its decision. Empty without a mark. */
    String markOf(String document) {
        VaultRef vault = users.asUser(sub, TestVaults::mine);
        DocumentId id = new DocumentId(UUID.fromString(document));
        DocumentContentV1 content =
                vaults.withVault(
                        vault.id(),
                        (tx, ref, open) -> {
                            LockedDocument stored = documents.one(tx, ref, id).orElseThrow();
                            UUID upload = stored.uploadId().value();
                            return records.openBelow(
                                    open, new DocumentFormat(), stored.record(), upload);
                        });
        assertEquals("TEST-letter", content.name());
        return content.duplicate()
                .map(mark ->
                        mark.kind()
                                + " "
                                + mark.otherDocumentId()
                                + mark.decision().map(answer -> " " + answer).orElse(""))
                .orElse("");
    }

    /** What the database holds of a document or an upload. */
    String rowOf(String table, String id) {
        return text(ROW_OF.strip() + table + " r WHERE r.id = ?::uuid", id);
    }

    void change(String statement, String id) {
        int changed =
                users.asUser(
                        sub, tx -> tx.update(statement, question -> question.setString(1, id)));
        assertEquals(1, changed);
    }

    String text(String question, String id) {
        return users.asUser(
                sub,
                tx ->
                        tx.one(
                                        question,
                                        statement -> statement.setString(1, id),
                                        row -> row.getString(1))
                                .orElseThrow());
    }
}
