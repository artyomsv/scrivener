package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.service.account.TestUsers;
import docvault.service.db.Tx;
import docvault.service.deletion.DeletionTarget;
import docvault.service.deletion.Deletions;
import docvault.service.deletion.dao.DeletionTaskDao;
import docvault.service.document.DocumentContentV1.Duplicate;
import docvault.service.document.UploadContentV1.MediaType;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.storage.ObjectName;
import docvault.service.vault.TestKeys;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** What the database says about one upload. */
public final class UploadRows {

    /** The smallest content that looks like a PDF, with a mark. */
    public static final String CONTENT = "%PDF-TEST";

    /** Its version or "gone", its documents, and the states of its deletions and of its files. */
    private static final String STATE =
            """
            WITH one AS (SELECT ?::uuid AS id)
            SELECT concat_ws(', ',
                     coalesce((SELECT 'v' || u.version FROM vault.upload u WHERE u.id = one.id),
                              'gone'),
                     (SELECT count(*) FROM vault.document d WHERE d.upload_id = one.id),
                     (SELECT string_agg(t.state, '+' ORDER BY t.state)
                        FROM vault.deletion_task t WHERE t.target_id = one.id),
                     (SELECT string_agg(o.state, '+' ORDER BY o.state)
                        FROM vault.stored_object o WHERE o.owner_id = one.id))
              FROM one
            """;

    private static final String NAME =
            "SELECT object_name FROM vault.stored_object WHERE owner_id = ?::uuid";

    private static final String DOCUMENT =
            "SELECT id::text FROM vault.document WHERE upload_id = ?::uuid";

    private UploadRows() {}

    static byte[] content() {
        return CONTENT.getBytes(StandardCharsets.US_ASCII);
    }

    static String state(TestUsers users, String sub, String upload) {
        return users.asUser(
                sub,
                tx ->
                        tx.one(
                                        STATE,
                                        statement -> statement.setString(1, upload),
                                        row -> row.getString(1))
                                .orElseThrow());
    }

    /** Some states come a moment after the answer, or after the end of the connection. */
    static void waitFor(TestUsers users, String sub, String upload, String expected)
            throws InterruptedException {
        Instant end = Instant.now().plus(Duration.ofSeconds(10));
        String state = state(users, sub, upload);
        while (!state.equals(expected) && Instant.now().isBefore(end)) {
            Thread.sleep(50);
            state = state(users, sub, upload);
        }
        assertEquals(expected, state);
    }

    /** The name of the only file of this upload. */
    static ObjectName fileName(TestUsers users, String sub, String upload) {
        return users.asUser(
                sub,
                tx ->
                        tx.one(
                                        NAME,
                                        statement -> statement.setString(1, upload),
                                        row -> new ObjectName(row.getObject(1, UUID.class)))
                                .orElseThrow());
    }

    /** The ID of the only document of this upload. */
    static String documentOf(TestUsers users, String sub, String upload) {
        return users.asUser(
                sub,
                tx ->
                        tx.one(
                                        DOCUMENT,
                                        statement -> statement.setString(1, upload),
                                        row -> row.getString(1))
                                .orElseThrow());
    }

    /** One more, as a split makes it. */
    static String addDocument(TestUsers users, String sub, String upload) {
        UploadId id = new UploadId(UUID.fromString(upload));
        return users.asUser(sub, tx -> addDocument(tx, id)).toString();
    }

    /** An announced upload of the user of this transaction. It takes {@link #CONTENT}. */
    public static UUID announce(Tx tx) {
        UUID id = add(tx, ReadingState.RECEIVING).value();
        new Deletions(new DeletionTaskDao())
                .plan(tx, TestVaults.mine(tx), DeletionTarget.UPLOAD, id, Duration.ofHours(1));
        return id;
    }

    /** Only the row of an upload in this state, without a file and without a document. */
    static UploadId add(Tx tx, ReadingState state) {
        VaultRef vault = TestVaults.mine(tx);
        UploadId id = new UploadId(UUID.randomUUID());
        UploadContentV1 content =
                new UploadContentV1(
                        "TEST-letter.pdf",
                        MediaType.PDF,
                        CONTENT.length(),
                        Optional.empty(),
                        Optional.empty(),
                        state,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        List.of());
        byte[] locked = TestKeys.lockNew(tx, vault, new UploadFormat(), id.value(), content);
        new UploadDao().add(tx, vault, id, locked);
        return id;
    }

    /** A document of the user of this transaction, the only one of its upload. */
    public static UUID addDocument(Tx tx) {
        return addDocument(tx, new UploadId(announce(tx)));
    }

    /** One more document of this upload. */
    static UUID addDocument(Tx tx, UploadId upload) {
        return addDocument(tx, upload, Optional.empty());
    }

    /** The same with this mark. */
    static UUID addDocument(Tx tx, UploadId upload, Optional<Duplicate> mark) {
        VaultRef vault = TestVaults.mine(tx);
        UUID id = UUID.randomUUID();
        DocumentContentV1 content =
                new DocumentContentV1(
                        upload.value(),
                        Optional.empty(),
                        Optional.empty(),
                        "TEST-letter",
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        mark,
                        Optional.empty(),
                        Optional.empty());
        byte[] locked = TestKeys.lockNew(tx, vault, new DocumentFormat(), id, content);
        new DocumentDao().add(tx, vault, new DocumentId(id), upload, locked);
        return id;
    }
}
