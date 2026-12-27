package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.service.account.TestUsers;
import docvault.service.db.Tx;
import docvault.service.deletion.DeletionTarget;
import docvault.service.deletion.Deletions;
import docvault.service.deletion.dao.DeletionTaskDao;
import docvault.service.document.UploadContentV1.MediaType;
import docvault.service.document.UploadContentV1.ReadingState;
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

    /** An announced upload of the user of this transaction. It takes {@link #CONTENT}. */
    public static UUID announce(Tx tx) {
        VaultRef vault = TestVaults.mine(tx);
        UUID id = UUID.randomUUID();
        UploadContentV1 announced =
                new UploadContentV1(
                        "TEST-letter.pdf",
                        MediaType.PDF,
                        CONTENT.length(),
                        Optional.empty(),
                        Optional.empty(),
                        ReadingState.RECEIVING,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        List.of());
        byte[] locked = TestKeys.lockNew(tx, vault, new UploadFormat(), id, announced);
        new UploadDao().add(tx, vault, new UploadId(id), locked);
        new Deletions(new DeletionTaskDao())
                .plan(tx, vault, DeletionTarget.UPLOAD, id, Duration.ofHours(1));
        return id;
    }
}
