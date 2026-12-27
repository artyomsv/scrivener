package docvault.service.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.session.SessionName;
import docvault.service.session.TestMemory;
import docvault.service.storage.dao.ObjectPurgeDao;
import docvault.service.storage.dao.StoredObjectDao;
import docvault.service.vault.DataKeys;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.function.Executable;

/** {@link StoredObjects} over the shared database and a storage in memory, with made-up users. */
public final class TestFiles implements AutoCloseable {

    /** A user with an open vault and a session, and the record that shall name the file. */
    public record Owner(VaultRef vault, SessionName session, UUID record) {}

    static final OwnerWork NOTHING = (tx, ref, vault, file) -> {};

    /** State, "t" when it can be deleted now, and the epoch of its data key. */
    private static final String ROWS =
            """
            SELECT concat_ws(' ', o.state, o.delete_after <= now(), 'key ' || k.epoch)
              FROM vault.stored_object o
              LEFT JOIN vault.data_key k ON k.record_type = 'stored_object' AND k.record_id = o.id
             WHERE o.owner_id = ? ORDER BY o.created_at
            """;

    private static final String COMPLETE =
            "SELECT count(*) FROM vault.stored_object WHERE owner_id = ? AND state = 'STORED'";

    public final TestMemory memory = new TestMemory(8);
    public final MemoryStore store = new MemoryStore();
    public final StoredObjects files = files(memory, memory.sql(), store);

    /**
     * The service itself.
     *
     * @param sql only for a file that is given up
     */
    static StoredObjects files(TestMemory memory, Sql sql, ObjectStore store) {
        return new StoredObjects(
                sql,
                memory.vaults,
                store,
                new Vaults(new VaultDao()),
                new DataKeys(new DataKeyDao()),
                new StoredObjectDao(),
                new ObjectPurgeDao());
    }

    public Owner owner() {
        VaultRef vault = memory.open();
        SessionName session = memory.addSession(memory.userOf(vault), TestMemory.IDLE);
        return new Owner(vault, session, UUID.randomUUID());
    }

    ObjectId write(Owner owner, long size) {
        return write(owner, size, new TestText(size), NOTHING);
    }

    ObjectId write(Owner owner, long size, InputStream content, OwnerWork work) {
        return files.write(owner.vault().id(), owner.session(), file(owner, size), content, work);
    }

    static NewObject file(Owner owner, long size) {
        return new NewObject(ObjectKind.UPLOAD_FILE, owner.record(), size);
    }

    InputStream open(Owner owner, ObjectId id) {
        return files.open(owner.vault().id(), owner.session(), id);
    }

    public byte[] read(Owner owner, ObjectId id) throws IOException {
        try (InputStream content = open(owner, id)) {
            return content.readAllBytes();
        }
    }

    /** What the database says about each file of this record, the oldest one first. */
    public List<String> rows(Owner owner) {
        return memory.users.asUser(
                memory.userOf(owner.vault()),
                tx ->
                        tx.list(
                                ROWS,
                                statement -> statement.setObject(1, owner.record()),
                                row -> row.getString(1)));
    }

    /** How many complete files this record has, inside of a transaction. */
    static int complete(Tx tx, Owner owner) {
        return tx.one(
                        COMPLETE,
                        statement -> statement.setObject(1, owner.record()),
                        row -> row.getInt(1))
                .orElseThrow();
    }

    public static Refusal assertRefused(ErrorCode code, Executable call) {
        Refusal refusal = assertThrows(Refusal.class, call);
        assertEquals(code, refusal.code());
        return refusal;
    }

    /** A content of this size that begins like a PDF. */
    public static InputStream pdf(long size) {
        byte[] head = "%PDF-TEST\n".getBytes(StandardCharsets.US_ASCII);
        return new SequenceInputStream(
                new ByteArrayInputStream(head), new TestText(size - head.length));
    }

    /** The content, and a step while it is on its way: after its first bytes, before its end. */
    static InputStream during(long size, Runnable step) {
        return during(new TestText(size), step);
    }

    /** The same for another content. */
    public static InputStream during(InputStream content, Runnable step) {
        return new FilterInputStream(content) {

            private boolean isDone;

            @Override
            public int read(byte[] target, int offset, int count) throws IOException {
                int got = super.read(target, offset, count);
                if (!isDone) {
                    isDone = true;
                    step.run();
                }
                return got;
            }
        };
    }

    @Override
    public void close() {
        memory.close();
    }
}
