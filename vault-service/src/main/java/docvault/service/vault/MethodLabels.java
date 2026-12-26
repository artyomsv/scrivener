package docvault.service.vault;

import docvault.crypto.ContentPart;
import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.NotOpened;
import docvault.crypto.Suite1;
import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The locked content of the unlock methods: the label, and the number of a recovery key
 * (docs/spec/02, section 9). Only an open vault can read and write it.
 */
@Singleton
class MethodLabels {

    private static final Suite1 SUITE = new Suite1();
    private static final UnlockMethodFormat FORMAT = new UnlockMethodFormat();
    private static final String TYPE = FORMAT.recordType();

    private final UnlockMethodDao methods;
    private final DataKeyDao dataKeys;

    @Inject
    MethodLabels(UnlockMethodDao methods, DataKeyDao dataKeys) {
        this.methods = methods;
        this.dataKeys = dataKeys;
    }

    /** A method without a label is not in the map. */
    Map<MethodId, UnlockMethodContentV1> all(Tx tx, VaultRef vault, OpenVault open) {
        Map<MethodId, UnlockMethodContentV1> labels = new HashMap<>();
        for (LockedLabel row : methods.labels(tx, vault)) {
            labels.put(row.method(), read(vault, open, row));
        }
        return labels;
    }

    /**
     * Writes the label with a new data key and deletes the old key. The caller holds the row of the
     * vault, so nobody else does the same now.
     *
     * @param all the methods of the vault. This one is among them
     */
    UnlockMethodContentV1 save(
            Tx tx,
            VaultRef vault,
            OpenVault open,
            StoredMethod method,
            String label,
            List<StoredMethod> all) {
        return save(tx, vault, open, method, label, keyNumber(method, all, all(tx, vault, open)));
    }

    /** The same with a number that the caller has asked for with {@link #nextNumber}. */
    UnlockMethodContentV1 save(
            Tx tx,
            VaultRef vault,
            OpenVault open,
            StoredMethod method,
            String label,
            Optional<Integer> number) {
        UnlockMethodContentV1 content = new UnlockMethodContentV1(label, number);
        DataKeyName name =
                new DataKeyName(
                        TYPE, method.id().value(), ContentPart.CONTENT, next(tx, vault, method));
        deleteKey(tx, vault, method.id());
        try (KeyBytes dataKey = KeyBytes.random()) {
            dataKeys.add(tx, vault, name, open.lockDataKey(name, dataKey));
            byte[] locked = SUITE.lock(dataKey, FORMAT.write(content), context(vault, name));
            methods.saveContent(tx, vault, method.id(), locked);
        }
        return content;
    }

    /** The method has no version of its own, so its data key counts (docs/spec/02, rule K6). */
    private int next(Tx tx, VaultRef vault, StoredMethod method) {
        return methods.labels(tx, vault).stream()
                .filter(row -> row.method().equals(method.id()))
                .mapToInt(row -> row.key().name().version() + 1)
                .findFirst()
                .orElse(1);
    }

    /** Also for a method that goes away. */
    void deleteKey(Tx tx, VaultRef vault, MethodId id) {
        dataKeys.deleteAll(tx, vault, List.of(new RecordName(TYPE, id.value())));
    }

    /**
     * 1 for the first recovery key, then one more than the one before (docs/spec/01, section 7.1).
     * Once it is stored, it stays. A recovery key without a label counts as the first one.
     */
    private static Optional<Integer> keyNumber(
            StoredMethod method,
            List<StoredMethod> all,
            Map<MethodId, UnlockMethodContentV1> known) {
        if (method.kind() != MethodKind.RECOVERY_KEY) {
            return Optional.empty();
        }
        Optional<Integer> own = numberOf(method, known);
        if (own.isPresent()) {
            return own;
        }
        return Optional.of(
                after(all.stream().filter(one -> !one.id().equals(method.id())).toList(), known));
    }

    /** For a new method, before the one that it follows is removed. Empty for a vault code. */
    Optional<Integer> nextNumber(
            Tx tx, VaultRef vault, OpenVault open, MethodKind kind, List<StoredMethod> all) {
        return kind == MethodKind.RECOVERY_KEY
                ? Optional.of(after(all, all(tx, vault, open)))
                : Optional.empty();
    }

    private static int after(
            List<StoredMethod> before, Map<MethodId, UnlockMethodContentV1> known) {
        return 1
                + before.stream()
                        .filter(one -> one.kind() == MethodKind.RECOVERY_KEY)
                        .mapToInt(one -> numberOf(one, known).orElse(1))
                        .max()
                        .orElse(0);
    }

    private static Optional<Integer> numberOf(
            StoredMethod method, Map<MethodId, UnlockMethodContentV1> known) {
        return Optional.ofNullable(known.get(method.id()))
                .flatMap(UnlockMethodContentV1::keyNumber);
    }

    private static UnlockMethodContentV1 read(VaultRef vault, OpenVault open, LockedLabel row) {
        byte[] locked = row.lockedContent();
        byte[] opened = new byte[0];
        try (KeyBytes dataKey = open.openDataKey(row.key())) {
            opened = SUITE.open(dataKey, locked, context(vault, row.key().name()));
            return FORMAT.read(locked[0], opened);
        } catch (NotOpened e) {
            Refusal refusal = new Refusal(ErrorCode.INTERNAL_ERROR);
            refusal.initCause(e);
            throw refusal;
        } finally {
            Arrays.fill(opened, (byte) 0);
        }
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
