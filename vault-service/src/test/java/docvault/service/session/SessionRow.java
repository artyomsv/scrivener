package docvault.service.session;

import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.NotOpened;
import docvault.crypto.Suite1;
import docvault.service.db.Binder;
import docvault.service.vault.dao.TestVaults;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** A row of session.vault_session as the database holds it. */
@SuppressWarnings("ArrayRecordComponent") // Nobody compares these records.
record SessionRow(
        UUID id,
        byte[] lookupId,
        String sub,
        String sid,
        UUID vault,
        int epoch,
        String device,
        byte[] lockedKey,
        Instant createdAt,
        Instant idleEndsAt,
        Instant totalEndsAt) {

    /** All sessions of the user, the oldest one first. */
    static List<SessionRow> of(TestVaults users, String user) {
        return users.asUser(
                user,
                tx ->
                        tx.list(
                                "SELECT * FROM session.vault_session ORDER BY created_at",
                                Binder.NONE,
                                SessionRow::read));
    }

    /** Opens the copy of the vault key with the secret of a cookie and this total end. */
    byte[] openKey(KeyBytes sessionSecret, Instant totalEnd) throws NotOpened {
        Suite1 suite = new Suite1();
        LockContext.Session bound = new LockContext.Session(vault, id, sub, sid, epoch, totalEnd);
        try (KeyBytes lockKey = suite.sessionLockKey(sessionSecret)) {
            return suite.open(lockKey, lockedKey, bound);
        }
    }

    private static SessionRow read(ResultSet row) throws SQLException {
        return new SessionRow(
                row.getObject("id", UUID.class),
                row.getBytes("lookup_id"),
                row.getString("sub"),
                row.getString("sid"),
                row.getObject("vault_id", UUID.class),
                row.getInt("epoch"),
                row.getString("device_type"),
                row.getBytes("locked_vault_key"),
                time(row, "created_at"),
                time(row, "idle_ends_at"),
                time(row, "total_ends_at"));
    }

    private static Instant time(ResultSet row, String column) throws SQLException {
        return row.getObject(column, OffsetDateTime.class).toInstant();
    }
}
