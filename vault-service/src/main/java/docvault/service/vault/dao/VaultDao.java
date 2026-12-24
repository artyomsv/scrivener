package docvault.service.vault.dao;

import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.vault.VaultId;

import jakarta.inject.Singleton;

import java.util.Optional;
import java.util.UUID;

/** The table vault.vault (docs/spec/02, section 5). */
@Singleton
public class VaultDao {

    /** The filter of the DAO. Row-level security is the second wall behind it. */
    private static final String MINE =
            """
            SELECT id, epoch FROM vault.vault
             WHERE owner_sub = current_setting('docvault.sub')
            """;

    /** The vault of the user of this transaction. Empty when this user has none. */
    public Optional<VaultRef> mine(Tx tx) {
        return tx.one(
                MINE,
                Binder.NONE,
                row ->
                        new VaultRef(
                                new VaultId(row.getObject("id", UUID.class)), row.getInt("epoch")));
    }
}
