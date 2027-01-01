package docvault.service.vault;

import static docvault.service.vault.AccountCall.answerOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.deletion.DeletionRound;
import docvault.service.storage.MemoryList;
import docvault.service.vault.UnlockUsers.User;
import io.vertx.core.json.JsonObject;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/** A user whose account is deleted, and what is left of the keys. */
record ClosingAccount(UnlockUsers users, User user, MemoryList list) {

    static final int WAIT = (int) Duration.ofDays(7).toMinutes();

    static final String TASK =
            "SELECT concat_ws(' ', step, state) FROM vault.deletion_task"
                    + " WHERE target_type = 'ACCOUNT'";

    static final String TASK_ID =
            "SELECT id::text FROM vault.deletion_task WHERE target_type = 'ACCOUNT'";

    /** Each place with a locked vault key or a locked data key. */
    static final String KEYS =
            """
            SELECT concat_ws(' ', (SELECT count(*) FROM vault.data_key),
                             (SELECT count(*) FROM vault.old_vault_key),
                             (SELECT count(*) FROM vault.unlock_method))
            """;

    static final String OLD_KEY =
            """
            INSERT INTO vault.old_vault_key (vault_id, old_epoch, new_epoch, locked_key)
            SELECT id, 7, 8, decode(repeat('00', 61), 'hex') FROM vault.vault
            """;

    /** S3 can still finish it, so the files and the rows of the account wait for it. */
    private static final String FILE_ON_ITS_WAY =
            """
            INSERT INTO vault.stored_object
              (id, vault_id, object_name, owner_type, owner_id, kind, padded_bytes)
            SELECT gen_random_uuid(), id, gen_random_uuid(), 'upload', gen_random_uuid(),
                   'UPLOAD_FILE', 256
              FROM vault.vault
            """;

    /** One data key, one old vault key and two methods. */
    static final String KEPT = "1 1 2";

    private static final String GONE = "0 0 0";

    /** A value with the number of its format. No key opens it. */
    static byte[] lockedKey() {
        byte[] key = new byte[61];
        key[0] = 1;
        return key;
    }

    /**
     * With a row in each table that holds a key. The deletion stays at the step KEYS, so a test can
     * look at what this step left.
     */
    static ClosingAccount add(UnlockUsers users, MemoryList list) throws Exception {
        User user = users.add();
        user.change(OLD_KEY);
        return new ClosingAccount(users, user, list).stayAtTheKeys();
    }

    /** With a file that is on its way. */
    ClosingAccount stayAtTheKeys() {
        user.change(FILE_ON_ITS_WAY);
        return this;
    }

    /** The deletion is due now. */
    void askAndWait() throws Exception {
        answerOf(202, AccountCall.withAFreshLogin(user.sub).delete());
        letPass(WAIT);
    }

    void letPass(int minutes) {
        users.connection.asUser(user.sub, tx -> DeletionRound.letPass(tx, minutes));
    }

    void assertKeysAreGone() {
        assertEquals(List.of("KEYS RUNNING"), user.texts(TASK));
        assertEquals(List.of(GONE), user.texts(KEYS));
    }

    void assertNothingHappened(String task) {
        assertEquals(List.of(task), user.texts(TASK));
        assertEquals(List.of(KEPT), user.texts(KEYS));
        assertFalse(hasEntry());
    }

    boolean hasEntry() {
        UUID task = UUID.fromString(user.texts(TASK_ID).getFirst());
        return list.entries.containsKey(task);
    }

    JsonObject entry() {
        return entryOf(user.texts(TASK_ID).getFirst());
    }

    JsonObject entryOf(String task) {
        String entry = list.entries.get(UUID.fromString(task));
        assertTrue(entry != null, "it is in the list");
        return new JsonObject(entry);
    }
}
