package docvault.service.vault;

import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.NotOpened;
import docvault.crypto.Suite1;
import docvault.service.content.RecordFormat;
import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Opens and locks the content of the records of all features (docs/spec/01, section 5). Each
 * version has its own data key, and the key of the version before goes in the same transaction.
 */
@Singleton
public class LockedRecords {

    private static final Suite1 SUITE = new Suite1();

    private final DataKeys keys;

    @Inject
    LockedRecords(DataKeys keys) {
        this.keys = keys;
    }

    /** A record that does not open is a fault of the storage, and no answer says more. */
    public <T> T open(OpenVault vault, RecordFormat<T> format, LockedRecord record) {
        if (record.lockedKey() == null) {
            throw new Refusal(ErrorCode.INTERNAL_ERROR);
        }
        DataKeyName name = name(format, record.id(), record.version());
        LockedDataKey row =
                new LockedDataKey(record.id(), name, record.keyEpoch(), record.lockedKey());
        byte[] envelope = record.lockedContent();
        try (KeyBytes key = vault.openDataKey(row)) {
            byte[] opened = SUITE.open(key, envelope, context(vault, name));
            return format.read(envelope[0], opened);
        } catch (NotOpened e) {
            Refusal refusal = new Refusal(ErrorCode.INTERNAL_ERROR);
            refusal.initCause(e);
            throw refusal;
        }
    }

    /**
     * For a list in which one damaged record must not hide the others.
     *
     * <p>It knows only the current vault key. A data key of an older epoch does not open and looks
     * damaged, so a key change in batches must add the old key here first.
     *
     * @return empty when the content or its data key is damaged or lost
     */
    public <T> Optional<T> openIfWhole(
            OpenVault vault, RecordFormat<T> format, LockedRecord record) {
        if (record.lockedKey() == null) {
            return Optional.empty();
        }
        // The vault got a new key after this transaction looked at it. Nothing is damaged.
        if (record.keyEpoch() > vault.epoch()) {
            throw new Refusal(ErrorCode.VAULT_LOCKED);
        }
        try {
            return Optional.of(open(vault, format, record));
        } catch (Refusal e) {
            // An older build does not know a newer format. Such a record is whole.
            if (e.getCause() instanceof NotOpened fault
                    && fault.reason() == NotOpened.Reason.NOT_OPENED) {
                return Optional.empty();
            }
            throw e;
        }
    }

    /**
     * Locks this version, writes its row and then its data key.
     *
     * @param vault the open one of this transaction
     * @param row writes the locked content. False when it changed nothing
     * @return what the row said. After false there is no new data key
     */
    public <T> boolean write(
            Tx tx, VaultRef ref, OpenVault vault, NewVersion<T> next, Predicate<byte[]> row) {
        if (!lock(tx, ref, vault, next, row)) {
            return false;
        }
        if (next.version() > 1) {
            keys.delete(tx, ref, name(next.format(), next.recordId(), next.version() - 1));
        }
        return true;
    }

    /**
     * Like {@link #write}, for a record type that keeps its old versions (docs/spec/02, rule K4).
     * Each version is a row with its own ID, and no data key goes.
     */
    public <T> boolean writeBeside(
            Tx tx, VaultRef ref, OpenVault vault, NewVersion<T> next, Predicate<byte[]> row) {
        return lock(tx, ref, vault, next, row);
    }

    /**
     * Like {@link #write}, after a damage. It takes away each data key of the record, because the
     * one of the version before can be lost.
     */
    <T> boolean writeAgain(
            Tx tx, VaultRef ref, OpenVault vault, NewVersion<T> next, Predicate<byte[]> row) {
        String type = next.format().recordType();
        keys.deleteAll(tx, ref, List.of(new RecordName(type, next.recordId())));
        return lock(tx, ref, vault, next, row);
    }

    private <T> boolean lock(
            Tx tx, VaultRef ref, OpenVault vault, NewVersion<T> next, Predicate<byte[]> row) {
        DataKeyName name = name(next.format(), next.recordId(), next.version());
        try (KeyBytes key = KeyBytes.random()) {
            byte[] content = next.format().write(next.content());
            if (!row.test(SUITE.lock(key, content, context(vault, name)))) {
                return false;
            }
            keys.add(tx, ref, name, vault.lockDataKey(name, key));
        }
        return true;
    }

    private static DataKeyName name(RecordFormat<?> format, UUID id, int version) {
        return new DataKeyName(format.recordType(), id, format.part(), version);
    }

    private static LockContext context(OpenVault vault, DataKeyName name) {
        return new LockContext.Content(
                vault.id().value(),
                name.recordType(),
                name.recordId(),
                name.part(),
                name.version());
    }
}
