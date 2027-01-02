package docvault.service.deletion;

import docvault.service.db.Sql;
import docvault.service.db.WorkerSql;
import docvault.service.deletion.RestoredTargets.Found;
import docvault.service.deletion.dao.RestoreDao;
import docvault.service.deletion.dao.RestoredTargetDao;
import docvault.service.log.CodeField;
import docvault.service.log.Field;
import docvault.service.log.HashField;
import docvault.service.log.IdField;
import docvault.service.log.ListHash;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.SafeLog;
import docvault.service.storage.CommandStorage;
import docvault.service.storage.DeleteList;
import docvault.service.storage.ObjectStoreException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The command "confirm-delete-list" (docs/spec/02, section 14.3). After a restore it shows what the
 * service would delete again. With "--real" and the hash of this list a person says yes to it. It
 * deletes nothing itself.
 */
public final class ConfirmDeleteList {

    private static final String REAL = "--real";

    private ConfirmDeleteList() {}

    /** Gives the exit code: 0 when it looked, or when the list is confirmed now. */
    public static int run(Map<String, String> environment, List<String> words) {
        if (!isValid(words)) {
            return refused(DeleteListFault.COMMAND_NOT_VALID, Optional.empty());
        }
        Optional<Sql> sql = WorkerSql.withKnownUsers(environment);
        if (sql.isEmpty()) {
            return refused(DeleteListFault.DATABASE_CONFIG_NOT_VALID, Optional.empty());
        }
        Optional<CommandStorage> opened = CommandStorage.open(environment);
        if (opened.isEmpty()) {
            return refused(DeleteListFault.STORAGE_CONFIG_NOT_VALID, Optional.empty());
        }
        try (CommandStorage storage = opened.get()) {
            return run(sql.get(), storage.deleteList(), words);
        }
    }

    static int run(Sql sql, DeleteList list, List<String> words) {
        if (!isValid(words)) {
            return refused(DeleteListFault.COMMAND_NOT_VALID, Optional.empty());
        }
        try {
            StoredDeleteList stored = StoredDeleteList.read(list);
            if (words.isEmpty()) {
                show(sql, stored);
            } else {
                confirm(sql, stored, new ListHash(words.getLast()));
            }
            return 0;
        } catch (DeleteListException e) {
            return refused(e.fault(), e.entry());
        } catch (ObjectStoreException e) {
            return refused(e.fault(), Optional.empty());
        } catch (RuntimeException e) {
            return refused(DeleteListFault.DATABASE_REFUSED, Optional.empty());
        }
    }

    private static boolean isValid(List<String> words) {
        return words.isEmpty()
                || (words.size() == 2
                        && words.getFirst().equals(REAL)
                        && ListHash.of(words.getLast()).isPresent());
    }

    /** An entry that came after the first run gives another hash, so nobody says yes to it. */
    private static void confirm(Sql sql, StoredDeleteList stored, ListHash seen) {
        if (!stored.hash().equals(seen)) {
            throw new DeleteListException(DeleteListFault.LIST_CHANGED);
        }
        RestoreDao restores = new RestoreDao();
        if (!sql.asWorker(tx -> restores.confirm(tx, seen.text()))) {
            throw new DeleteListException(DeleteListFault.NOT_RESTORED);
        }
        SafeLog.info(
                LogEvent.DELETE_LIST_CONFIRMED,
                count(stored.entries().size()),
                new HashField(HashField.Name.LIST_HASH, seen));
    }

    private static void show(Sql sql, StoredDeleteList stored) {
        Map<StoredEntry.What, Found> found =
                new RestoredTargets(sql, new RestoreDao(), new RestoredTargetDao())
                        .find(stored.entries());
        for (DeletionTarget target : DeletionTarget.values()) {
            List<StoredEntry> entries =
                    stored.entries().stream()
                            .filter(entry -> entry.what().target() == target)
                            .toList();
            List<StoredEntry> there =
                    entries.stream().filter(entry -> found.get(entry.what()).isThere()).toList();
            there.forEach(entry ->
                    SafeLog.info(
                            LogEvent.DELETE_LIST_TARGET, type(target), entryField(entry.name())));
            if (!entries.isEmpty()) {
                SafeLog.info(
                        LogEvent.DELETE_LIST_SEEN,
                        type(target),
                        count(entries.size()),
                        new NumberField(NumberField.Name.WITH_TARGET, there.size()),
                        new NumberField(
                                NumberField.Name.WITHOUT_TARGET, entries.size() - there.size()));
            }
        }
        SafeLog.info(
                LogEvent.DELETE_LIST_SEEN,
                count(stored.entries().size()),
                new HashField(HashField.Name.LIST_HASH, stored.hash()));
    }

    private static CodeField type(DeletionTarget target) {
        return new CodeField(CodeField.Name.TARGET_TYPE, target);
    }

    private static NumberField count(int number) {
        return new NumberField(NumberField.Name.COUNT, number);
    }

    private static IdField entryField(UUID entry) {
        return new IdField(IdField.Name.ENTRY_ID, entry);
    }

    private static int refused(Enum<?> fault, Optional<UUID> entry) {
        List<Field> fields = new ArrayList<>();
        fields.add(new CodeField(CodeField.Name.FAILURE_CODE, fault));
        entry.ifPresent(name -> fields.add(entryField(name)));
        SafeLog.error(LogEvent.DELETE_LIST_REFUSED, null, fields.toArray(Field[]::new));
        return 1;
    }
}
