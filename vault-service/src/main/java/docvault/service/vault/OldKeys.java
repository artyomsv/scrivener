package docvault.service.vault;

import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.NotOpened;
import docvault.crypto.Suite1;
import docvault.service.db.Tx;
import docvault.service.log.AlarmKind;
import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.KeyChangeDao;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * The vault key of the epoch before, which a running key change still needs (docs/spec/01, section
 * 16.1). The vault opens only together with it, else many records would look lost.
 */
@Singleton
public class OldKeys {

    private static final Suite1 SUITE = new Suite1();
    private static final int KEY_SIZE = 32;

    /**
     * What stands beside a tested vault key.
     *
     * @param isComplete false when a key change runs and its old key does not open. Then the vault
     *     stays closed
     * @param key the caller closes it
     * @param alarms the vault opens, but the operator must look
     */
    // holds content
    public record Found(boolean isComplete, Optional<KeyBytes> key, List<AlarmKind> alarms) {
        @Override
        public String toString() {
            return "Found";
        }
    }

    private final KeyChangeDao changes;
    private final DataKeyDao dataKeys;

    @Inject
    OldKeys(KeyChangeDao changes, DataKeyDao dataKeys) {
        this.changes = changes;
        this.dataKeys = dataKeys;
    }

    /**
     * The caller holds the row of the vault. Both epochs come from that row, never from the stored
     * old key: somebody can have changed it.
     *
     * @param vaultKey has passed both tests of section 6.2
     */
    public Found find(Tx tx, VaultRef vault, KeyBytes vaultKey) {
        boolean isRunning =
                changes.newest(tx, vault)
                        .filter(change -> change.state() != KeyChangeState.DONE)
                        .isPresent();
        List<OldVaultKey> rows = changes.oldKeys(tx, vault);
        Optional<OldVaultKey> own =
                rows.stream().filter(row -> isRunning && isOf(vault, row)).findFirst();
        List<AlarmKind> alarms = new ArrayList<>();
        if (rows.size() > own.stream().count()) {
            alarms.add(AlarmKind.OLD_KEY_LEFT);
        }
        if (dataKeys.hasOlder(tx, vault, isRunning ? vault.epoch() - 1 : vault.epoch())) {
            alarms.add(AlarmKind.OLD_ROW_UNREADABLE);
        }
        Optional<KeyBytes> key = own.flatMap(row -> open(vault, vaultKey, row.lockedKey()));
        return new Found(!isRunning || key.isPresent(), key, List.copyOf(alarms));
    }

    /** After the commit, because a transaction can run twice. */
    public static void tell(List<AlarmKind> alarms) {
        alarms.forEach(kind ->
                SafeLog.warn(
                        LogEvent.SECURITY_ALARM, new CodeField(CodeField.Name.FAILURE_CODE, kind)));
    }

    private static boolean isOf(VaultRef vault, OldVaultKey row) {
        return row.newEpoch() == vault.epoch() && row.oldEpoch() == vault.epoch() - 1;
    }

    private static Optional<KeyBytes> open(VaultRef vault, KeyBytes vaultKey, byte[] locked) {
        LockContext.OldVaultKey bound =
                new LockContext.OldVaultKey(vault.id().value(), vault.epoch() - 1, vault.epoch());
        byte[] opened;
        try {
            opened = SUITE.open(vaultKey, locked, bound);
        } catch (NotOpened e) {
            return Optional.empty();
        }
        try {
            return opened.length == KEY_SIZE
                    ? Optional.of(KeyBytes.copyOf(opened))
                    : Optional.empty();
        } finally {
            Arrays.fill(opened, (byte) 0);
        }
    }
}
