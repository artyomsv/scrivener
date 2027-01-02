package docvault.service.deletion.dao;

import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.deletion.DeletionTarget;
import docvault.service.vault.VaultId;
import jakarta.inject.Singleton;
import java.util.Optional;
import java.util.UUID;

/**
 * Looks after a restore if a target of the delete list is in the database again (docs/spec/02,
 * section 14.3). It works as the user of the target, so it never sees the record of another one.
 */
@Singleton
public class RestoredTargetDao {

    /**
     * What a user has in the backup.
     *
     * @param isKnown the user has a row
     */
    public record Account(boolean isKnown, Optional<VaultId> vault) {}

    private static final String ACCOUNT =
            """
            SELECT EXISTS (SELECT 1 FROM vault.app_user
                            WHERE sub = current_setting('docvault.sub')),
                   (SELECT id FROM vault.vault WHERE owner_sub = current_setting('docvault.sub'))
            """;

    private static final String HAS_UPLOAD =
            "SELECT EXISTS (SELECT 1 FROM vault.upload WHERE vault_id = ? AND id = ?)";

    private static final String HAS_DOCUMENT =
            "SELECT EXISTS (SELECT 1 FROM vault.document WHERE vault_id = ? AND id = ?)";

    private static final String HAS_METHOD =
            "SELECT EXISTS (SELECT 1 FROM vault.unlock_method WHERE vault_id = ? AND id = ?)";

    public Account account(Tx tx) {
        return tx.one(
                        ACCOUNT,
                        Binder.NONE,
                        row ->
                                new Account(
                                        row.getBoolean(1),
                                        Optional.ofNullable(row.getObject(2, UUID.class))
                                                .map(VaultId::new)))
                .orElseThrow();
    }

    /** True when the vault of this user has the record. */
    public boolean isThere(Tx tx, VaultId vault, DeletionTarget target, UUID targetId) {
        return switch (target) {
            case UPLOAD -> ask(tx, HAS_UPLOAD, vault, targetId);
            case DOCUMENT -> ask(tx, HAS_DOCUMENT, vault, targetId);
            case UNLOCK_METHOD -> ask(tx, HAS_METHOD, vault, targetId);
            default -> throw new IllegalStateException("this target has no question yet");
        };
    }

    private static boolean ask(Tx tx, String sql, VaultId vault, UUID targetId) {
        return tx.one(
                        sql,
                        statement -> {
                            statement.setObject(1, vault.value());
                            statement.setObject(2, targetId);
                        },
                        row -> row.getBoolean(1))
                .orElseThrow();
    }
}
