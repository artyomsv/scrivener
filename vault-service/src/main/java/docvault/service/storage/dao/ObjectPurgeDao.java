package docvault.service.storage.dao;

import docvault.service.db.Tx;
import docvault.service.storage.ObjectId;
import jakarta.inject.Singleton;

/**
 * The table vault.stored_object for the worker role (docs/spec/02, sections 7.2 and 12). It has no
 * user, so it also works while the vault is closed.
 */
@Singleton
public class ObjectPurgeDao {

    private static final String GIVE_UP =
            """
            UPDATE vault.stored_object SET state = 'DELETE_PENDING', delete_after = now()
             WHERE id = ? AND state = 'WRITING'
            """;

    /**
     * The write of this file failed, so it can be deleted now. A complete file stays: its last
     * transaction can have ended well without an answer to the service.
     *
     * @return false when nothing changed
     */
    public boolean giveUp(Tx tx, ObjectId id) {
        return tx.update(GIVE_UP, statement -> statement.setObject(1, id.value())) == 1;
    }
}
