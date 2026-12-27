package docvault.service.vault;

import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.NotOpened;
import docvault.crypto.Suite1;
import docvault.service.content.ContentRefusedException;
import docvault.service.content.RecordFormat;
import docvault.service.db.Tx;
import docvault.service.log.Field;
import docvault.service.log.IdField;
import docvault.service.log.LogEvent;
import docvault.service.log.RecordField;
import docvault.service.log.RecordType;
import docvault.service.log.SafeLog;
import docvault.service.session.OpenVault;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;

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

    /**
     * For a record that has only the vault above it.
     *
     * <p>A record that does not open is a fault of the storage, and no answer says more.
     */
    public <T> T open(OpenVault vault, RecordFormat<T> format, LockedRecord record) {
        T content = opened(vault, format, record);
        if (format.parentOf(content).isPresent()) {
            throw new IllegalArgumentException("not the way to open this record type");
        }
        return content;
    }

    /**
     * For a record that has another row above it. The column with this row is readable, so somebody
     * with the database can change it. The locked content says which row is the right one
     * (docs/spec/02, section 10.1).
     *
     * @param parent the ID in the readable column
     */
    public <T> T openBelow(
            OpenVault vault, RecordFormat<T> format, LockedRecord record, UUID parent) {
        T content = opened(vault, format, record);
        if (isMoved(format, content, parent)) {
            throw new Refusal(ErrorCode.INTERNAL_ERROR);
        }
        return content;
    }

    /** A moved record is an alarm, also in a list that goes on without it. */
    private static <T> boolean isMoved(RecordFormat<T> format, T content, UUID parent) {
        boolean isMoved = !format.parentOf(content).equals(Optional.of(parent));
        if (isMoved) {
            SafeLog.error(LogEvent.RECORD_MOVED, null, typeOf(format));
        }
        return isMoved;
    }

    private static <T> T opened(OpenVault vault, RecordFormat<T> format, LockedRecord record) {
        if (record.lockedKey() == null) {
            throw new Refusal(ErrorCode.INTERNAL_ERROR);
        }
        DataKeyName name = name(format, record.id(), record.version());
        LockedDataKey row =
                new LockedDataKey(record.id(), name, record.keyEpoch(), record.lockedKey());
        byte[] envelope = record.lockedContent();
        byte[] opened = new byte[0];
        try (KeyBytes key = vault.openDataKey(row)) {
            opened = SUITE.open(key, envelope, context(vault, name));
            return format.read(envelope[0], opened);
        } catch (NotOpened e) {
            Refusal refusal = new Refusal(ErrorCode.INTERNAL_ERROR);
            refusal.initCause(e);
            throw reported(refusal, format, record);
        } catch (Refusal | ContentRefusedException e) {
            // The open vault refuses like this when the data key does not open.
            throw reported(e, format, record);
        } finally {
            Arrays.fill(opened, (byte) 0);
        }
    }

    /** An unknown format is an alarm (docs/spec/02, section 10). */
    private static RuntimeException reported(
            RuntimeException fault, RecordFormat<?> format, LockedRecord record) {
        if (isUnknownFormat(fault)) {
            RecordField type = typeOf(format);
            Field[] fields =
                    idOf(format, record)
                            .map(id -> new Field[] {type, id})
                            .orElseGet(() -> new Field[] {type});
            SafeLog.error(LogEvent.RECORD_FORMAT_UNKNOWN, null, fields);
        }
        return fault;
    }

    private static RecordField typeOf(RecordFormat<?> format) {
        return new RecordField(RecordField.Name.RECORD_TYPE, new RecordType(format.recordType()));
    }

    private static boolean isUnknownFormat(RuntimeException fault) {
        if (fault instanceof ContentRefusedException refused) {
            return refused.reason() == ContentRefusedException.Reason.UNKNOWN_VERSION;
        }
        return fault.getCause() instanceof NotOpened cause
                && cause.reason() == NotOpened.Reason.UNKNOWN_FORMAT;
    }

    /** The log names no document and no vault (docs/spec/09, section 16.1). */
    private static Optional<Field> idOf(RecordFormat<?> format, LockedRecord record) {
        return switch (format.recordType()) {
            case "unlock_method" -> Optional.of(new IdField(IdField.Name.METHOD_ID, record.id()));
            case "period" -> Optional.of(new IdField(IdField.Name.PERIOD_ID, record.id()));
            default -> Optional.empty();
        };
    }

    /**
     * For a list in which one damaged record must not hide the others.
     *
     * @return empty when the content or its data key is damaged or lost
     */
    public <T> Optional<T> openIfWhole(
            OpenVault vault, RecordFormat<T> format, LockedRecord record) {
        return look(vault, format, record).content();
    }

    /**
     * The same, and it says if nobody may write over the record. While a key change runs, this is
     * so for each data key that does not open: somebody can have raised its epoch, and the old key
     * still opens it.
     */
    public <T> OpenedRecord<T> look(OpenVault vault, RecordFormat<T> format, LockedRecord record) {
        return look(vault, format, record, () -> open(vault, format, record));
    }

    /**
     * The same for a record that has another row above it. A moved record counts as damaged.
     *
     * @param parent the ID in the readable column
     */
    public <T> OpenedRecord<T> lookBelow(
            OpenVault vault, RecordFormat<T> format, LockedRecord record, UUID parent) {
        OpenedRecord<T> found = look(vault, format, record, () -> opened(vault, format, record));
        boolean isMoved =
                found.content().filter(content -> isMoved(format, content, parent)).isPresent();
        return isMoved ? OpenedRecord.damaged() : found;
    }

    private static <T> OpenedRecord<T> look(
            OpenVault vault, RecordFormat<T> format, LockedRecord record, Supplier<T> opening) {
        if (record.lockedKey() == null) {
            return OpenedRecord.damaged();
        }
        // The vault got a new key after this transaction looked at it. Nothing is damaged.
        if (record.keyEpoch() > vault.epoch()) {
            throw new Refusal(ErrorCode.VAULT_LOCKED);
        }
        try {
            return OpenedRecord.whole(opening.get());
        } catch (Refusal e) {
            // An older build does not know a newer format. Such a record is whole.
            if (!isNotOpened(e)) {
                throw e;
            }
            boolean isOldKeyNeeded = record.keyEpoch() < vault.epoch() || vault.hasOldKey();
            return isOldKeyNeeded && !opensKey(vault, format, record)
                    ? OpenedRecord.withoutKey()
                    : OpenedRecord.damaged();
        }
    }

    private static boolean isNotOpened(Refusal refusal) {
        return refusal.getCause() instanceof NotOpened fault
                && fault.reason() == NotOpened.Reason.NOT_OPENED;
    }

    private static boolean opensKey(OpenVault vault, RecordFormat<?> format, LockedRecord record) {
        DataKeyName name = name(format, record.id(), record.version());
        try (KeyBytes key =
                vault.openDataKey(
                        new LockedDataKey(
                                record.id(), name, record.keyEpoch(), record.lockedKey()))) {
            return key != null;
        } catch (Refusal e) {
            return false;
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
        requireKept(next, false);
        if (!lock(tx, ref, vault, next, row)) {
            return false;
        }
        if (next.version() > 1 && !next.format().recordType().equals("document")) {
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
        requireKept(next, true);
        return lock(tx, ref, vault, next, row);
    }

    /** The wrong method would leave an old data key, or would look for one that is not there. */
    private static void requireKept(NewVersion<?> next, boolean isKept) {
        if (next.format().keepsVersions() != isKept) {
            throw new IllegalArgumentException("not the way to write this record type");
        }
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
