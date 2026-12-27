package docvault.service.vault;

import docvault.crypto.ContentPart;
import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.Suite1;
import docvault.service.db.Tx;
import docvault.service.log.IdField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.session.OpenVault;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * The locked content of the unlock methods: the label, and the number of a recovery key
 * (docs/spec/02, section 9). Only an open vault can read and write it.
 */
@Singleton
class MethodLabels {

    private static final Suite1 SUITE = new Suite1();
    private static final UnlockMethodFormat FORMAT = new UnlockMethodFormat();
    private static final String TYPE = FORMAT.recordType();

    /** Also the number of a recovery key that has none in its content. */
    static final int FIRST = 1;

    private static final UnlockMethodContentV1 NO_CONTENT =
            new UnlockMethodContentV1(Optional.empty(), Optional.empty());

    private final VaultDao vaults;
    private final UnlockMethodDao methods;
    private final DataKeyDao dataKeys;
    private final LockedRecords records;

    @Inject
    MethodLabels(
            VaultDao vaults, UnlockMethodDao methods, DataKeyDao dataKeys, LockedRecords records) {
        this.vaults = vaults;
        this.methods = methods;
        this.dataKeys = dataKeys;
        this.records = records;
    }

    /**
     * A method without a content is not in the map. A content that does not open is empty there and
     * gets a line in the log: the user needs the ID of its method to write it again, and the
     * operator needs it to look for its key.
     */
    Map<MethodId, OpenedRecord<UnlockMethodContentV1>> all(Tx tx, VaultRef vault, OpenVault open) {
        return some(tx, vault, open, id -> true);
    }

    private Map<MethodId, OpenedRecord<UnlockMethodContentV1>> some(
            Tx tx, VaultRef vault, OpenVault open, Predicate<MethodId> wanted) {
        Map<MethodId, OpenedRecord<UnlockMethodContentV1>> labels = new HashMap<>();
        for (LockedLabel row : methods.labels(tx, vault)) {
            if (!wanted.test(row.method())) {
                continue;
            }
            OpenedRecord<UnlockMethodContentV1> content = read(open, row);
            if (content.content().isEmpty()) {
                SafeLog.warn(
                        content.isOldKeyMissing()
                                ? LogEvent.OLD_KEY_MISSING
                                : LogEvent.METHOD_CONTENT_DAMAGED,
                        new IdField(IdField.Name.METHOD_ID, row.method().value()));
            }
            labels.put(row.method(), content);
        }
        return labels;
    }

    /**
     * A damaged content is named in the view, as in {@link #all}. No other label is read, so none
     * can stop it.
     */
    MethodView view(Tx tx, VaultRef vault, OpenVault open, StoredMethod method) {
        return MethodView.of(method, some(tx, vault, open, method.id()::equals));
    }

    /**
     * Changes the label and keeps the number. It works also when the old content is damaged,
     * because nothing else can repair it. Without the key of its epoch it is refused: the operator
     * can perhaps still save it. The caller holds the row of the vault, so nobody else does the
     * same now.
     */
    UnlockMethodContentV1 change(
            Tx tx, VaultRef vault, OpenVault open, StoredMethod method, String label) {
        // Also for a code: it refuses a content of a newer build, which must not be written over.
        int number = numberOf(tx, vault, open, method);
        Optional<Integer> kept =
                method.kind() == MethodKind.RECOVERY_KEY ? Optional.of(number) : Optional.empty();
        return write(tx, vault, open, method.id(), Optional.of(label), kept);
    }

    private int numberOf(Tx tx, VaultRef vault, OpenVault open, StoredMethod key) {
        Optional<LockedLabel> row = row(tx, vault, key.id());
        if (row.isEmpty()) {
            return FIRST;
        }
        OpenedRecord<UnlockMethodContentV1> label = read(open, row.get());
        if (label.isOldKeyMissing()) {
            throw new Refusal(ErrorCode.OLD_KEY_MISSING);
        }
        return label.content()
                .map(content -> content.keyNumber().orElse(FIRST))
                .orElseGet(() -> likelyNumberOf(tx, vault, key));
    }

    /**
     * The number of a damaged key (docs/spec/01, section 7.1). The newest key has the highest
     * number so far. An ACTIVE one with an unfinished key beside it is older than that. It is wrong
     * only when a newer key was made and removed again.
     */
    private int likelyNumberOf(Tx tx, VaultRef vault, StoredMethod damaged) {
        boolean hasNewer =
                damaged.state() == MethodState.ACTIVE
                        && methods.all(tx, vault).stream()
                                .anyMatch(key ->
                                        key.kind() == damaged.kind()
                                                && key.state() != MethodState.ACTIVE);
        int last = vaults.lastKeyNumber(tx, vault);
        return Math.max(FIRST, hasNewer ? last - 1 : last);
    }

    /**
     * Writes the content with a new data key and deletes the old key. The caller holds the row of
     * the vault.
     */
    UnlockMethodContentV1 write(
            Tx tx,
            VaultRef vault,
            OpenVault open,
            MethodId id,
            Optional<String> label,
            Optional<Integer> number) {
        UnlockMethodContentV1 content = new UnlockMethodContentV1(label, number);
        DataKeyName name =
                new DataKeyName(TYPE, id.value(), ContentPart.CONTENT, nextVersion(tx, vault, id));
        deleteKey(tx, vault, id);
        try (KeyBytes dataKey = KeyBytes.random()) {
            dataKeys.add(tx, vault, name, open.lockDataKey(name, dataKey));
            byte[] locked = SUITE.lock(dataKey, FORMAT.write(content), context(vault, name));
            methods.saveContent(tx, vault, id, locked);
        }
        number.ifPresent(given -> vaults.raiseKeyNumber(tx, vault, given));
        return content;
    }

    /** The method has no version of its own, so its data key counts (docs/spec/02, rule K6). */
    private int nextVersion(Tx tx, VaultRef vault, MethodId id) {
        return row(tx, vault, id)
                .flatMap(LockedLabel::key)
                .map(key -> key.name().version() + 1)
                .orElse(1);
    }

    private Optional<LockedLabel> row(Tx tx, VaultRef vault, MethodId id) {
        return methods.labels(tx, vault).stream()
                .filter(row -> row.method().equals(id))
                .findFirst();
    }

    /** Also for a method that goes away. */
    void deleteKey(Tx tx, VaultRef vault, MethodId id) {
        dataKeys.deleteAll(tx, vault, List.of(new RecordName(TYPE, id.value())));
    }

    /**
     * Takes away the data key of each damaged label. The label stays damaged, and the user can
     * still write it again. A content of a newer build is refused, and a label that waits for the
     * operator keeps its key.
     *
     * @param open has the key of the epoch of the vault
     */
    void deleteKeysOfDamaged(
            Tx tx, VaultRef vault, OpenVault open, List<StoredMethod> methodsThatStay) {
        Set<MethodId> ids =
                methodsThatStay.stream().map(StoredMethod::id).collect(Collectors.toSet());
        some(tx, vault, open, ids::contains)
                .forEach((id, label) -> {
                    if (label.content().isEmpty() && !label.isOldKeyMissing()) {
                        deleteKey(tx, vault, id);
                    }
                });
    }

    /**
     * The number of a new recovery key, before the one that it follows is removed (docs/spec/01,
     * section 7.1). No paper of an UNTESTED key exists, so the next key takes its number. A damaged
     * number is not known. Then the counter of the vault goes on, so no number comes twice. Empty
     * for a vault code.
     *
     * @param all the methods of the vault without the new one
     */
    Optional<Integer> nextNumber(
            Tx tx, VaultRef vault, OpenVault open, MethodKind kind, List<StoredMethod> all) {
        if (kind != MethodKind.RECOVERY_KEY) {
            return Optional.empty();
        }
        List<StoredMethod> keys = all.stream().filter(key -> key.kind() == kind).toList();
        // The label of a vault code has nothing to do with it, and must not stop it.
        Set<MethodId> ids = keys.stream().map(StoredMethod::id).collect(Collectors.toSet());
        Map<MethodId, OpenedRecord<UnlockMethodContentV1>> contents =
                some(tx, vault, open, ids::contains);
        // The keys of before can be gone.
        int last = vaults.lastKeyNumber(tx, vault);
        for (StoredMethod key : keys) {
            Optional<UnlockMethodContentV1> content =
                    contents.getOrDefault(key.id(), OpenedRecord.whole(NO_CONTENT)).content();
            Optional<Integer> number = content.flatMap(UnlockMethodContentV1::keyNumber);
            if (key.state() != MethodState.UNTESTED) {
                last = Math.max(last, number.orElse(FIRST));
            } else if (number.isPresent()) {
                return number;
            } else if (content.isPresent() && keys.size() == 1) {
                // A closed vault made it, and it makes only the first one.
                return Optional.of(FIRST);
            }
        }
        return Optional.of(last + 1);
    }

    /** A content of a newer build is refused, so nobody repairs it. */
    private OpenedRecord<UnlockMethodContentV1> read(OpenVault open, LockedLabel row) {
        UUID id = row.method().value();
        byte[] content = row.lockedContent();
        LockedRecord record =
                row.key()
                        .map(key ->
                                new LockedRecord(
                                        id,
                                        key.name().version(),
                                        content,
                                        key.lockedKey(),
                                        key.epoch()))
                        .orElseGet(() -> new LockedRecord(id, 0, content, null, 0));
        return records.look(open, FORMAT, record);
    }

    private static LockContext.Content context(VaultRef vault, DataKeyName name) {
        return new LockContext.Content(
                vault.id().value(),
                name.recordType(),
                name.recordId(),
                name.part(),
                name.version());
    }
}
