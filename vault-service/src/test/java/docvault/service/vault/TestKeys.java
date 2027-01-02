package docvault.service.vault;

import docvault.crypto.ContentPart;
import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.MethodList;
import docvault.crypto.NotOpened;
import docvault.crypto.SealContext;
import docvault.crypto.SealKeyPair;
import docvault.crypto.Suite1;
import docvault.service.content.RecordFormat;
import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.UnlockCheckDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Gives a made-up vault real keys, so that an unlock key opens it. */
public final class TestKeys {

    /** 32 letters, so a test can send them as a text and look for them. */
    static final String CODE_KEY = "TEST-unlock-key-of-32-bytes-0001";

    static final String RECOVERY_KEY = "TEST-unlock-key-of-32-bytes-0002";

    /** The vault key of each vault that names no other one. */
    static final KeyBytes VAULT_KEY = KeyBytes.random();

    private static final Suite1 SUITE = new Suite1();
    private static final UnlockMethodDao METHODS = new UnlockMethodDao();

    private TestKeys() {}

    /** An ACTIVE vault with a tested vault code and a tested recovery key. */
    static void put(Tx tx, KeyBytes vaultKey) {
        tx.update("DELETE FROM vault.unlock_method", Binder.NONE);
        // The other records keep their keys. They open again when the vault key is the same.
        tx.update("DELETE FROM vault.data_key WHERE record_type = 'vault'", Binder.NONE);
        VaultRow vault = new VaultDao().myRow(tx).orElseThrow();
        List<MethodList.Method> list = new ArrayList<>();
        list.add(addMethod(tx, vault.ref(), MethodKind.VAULT_CODE, vaultKey));
        list.add(addMethod(tx, vault.ref(), MethodKind.RECOVERY_KEY, vaultKey));
        byte[] check =
                SUITE.methodListCheck(
                        vaultKey,
                        new MethodList(vault.ref().id().value(), vault.ref().epoch(), list));
        byte[] content = lockContent(tx, vault, vaultKey);
        tx.update(
                """
                UPDATE vault.vault
                   SET state = 'ACTIVE', method_list_check = ?, locked_content = ?
                """,
                statement -> {
                    statement.setBytes(1, check);
                    statement.setBytes(2, content);
                });
    }

    private static MethodList.Method addMethod(
            Tx tx, VaultRef vault, MethodKind kind, KeyBytes vaultKey) {
        MethodId id = new MethodId(UUID.randomUUID());
        METHODS.add(tx, vault, id, kind);
        byte[] publicKey = publicKeyOf(vault, id, kind);
        byte[] sealed = seal(vault, id, publicKey, vaultKey.copy());
        if (!METHODS.enrol(tx, vault, id, publicKey, sealed) || !METHODS.activate(tx, vault, id)) {
            throw new IllegalStateException("The method did not become ACTIVE");
        }
        return new MethodList.Method(
                id.value(),
                MethodList.Kind.valueOf(kind.name()),
                MethodList.State.ACTIVE,
                publicKey,
                vault.epoch());
    }

    static MethodId codeOf(Tx tx, VaultRef vault) {
        return METHODS.all(tx, vault).stream()
                .filter(method -> method.kind() == MethodKind.VAULT_CODE)
                .findFirst()
                .orElseThrow()
                .id();
    }

    static byte[] publicKeyOf(VaultRef vault, MethodId id, MethodKind kind) {
        String text = kind == MethodKind.VAULT_CODE ? CODE_KEY : RECOVERY_KEY;
        try (KeyBytes unlockKey = KeyBytes.copyOf(text.getBytes(StandardCharsets.US_ASCII));
                SealKeyPair pair = SUITE.methodKeyPair(unlockKey, vault.id().value(), id.value())) {
            return pair.publicKey();
        }
    }

    static byte[] seal(VaultRef vault, MethodId id, byte[] publicKey, byte[] content) {
        return seal(vault, vault.epoch(), id, publicKey, content);
    }

    static byte[] seal(VaultRef vault, int epoch, MethodId id, byte[] publicKey, byte[] content) {
        return SUITE.seal(
                publicKey, content, new SealContext.Method(vault.id().value(), id.value(), epoch));
    }

    private static byte[] lockContent(Tx tx, VaultRow vault, KeyBytes vaultKey) {
        UUID id = vault.ref().id().value();
        VaultContentV1 content = new VaultContentV1(Optional.empty(), Optional.empty(), List.of());
        DataKeyName name = new DataKeyName("vault", id, ContentPart.CONTENT, vault.version());
        return lock(tx, vault.ref(), vaultKey, name, new VaultFormat().write(content));
    }

    /**
     * Locks the content of a new record as the service does, and adds its data key. The vault of
     * {@link #VAULT_KEY} opens it.
     */
    public static <T> byte[] lockNew(
            Tx tx, VaultRef vault, RecordFormat<T> format, UUID id, T content) {
        DataKeyName name = new DataKeyName(format.recordType(), id, format.part(), 1);
        return lock(tx, vault, VAULT_KEY, name, format.write(content));
    }

    private static byte[] lock(
            Tx tx, VaultRef vault, KeyBytes vaultKey, DataKeyName name, byte[] content) {
        try (KeyBytes dataKey = KeyBytes.random()) {
            add(tx, vault, vaultKey, name, dataKey);
            return SUITE.lock(dataKey, content, contextOf(vault, name));
        }
    }

    private static LockContext contextOf(VaultRef vault, DataKeyName name) {
        return new LockContext.Content(
                vault.id().value(),
                name.recordType(),
                name.recordId(),
                name.part(),
                name.version());
    }

    /** The opposite of {@link #lockNew}, for each record of a vault of {@link #VAULT_KEY}. */
    public static byte[] open(VaultRef vault, LockedDataKey key, byte[] locked) throws NotOpened {
        byte[] opened =
                SUITE.open(
                        VAULT_KEY, key.lockedKey(), contextOfKey(vault, key.name(), key.epoch()));
        try (KeyBytes dataKey = KeyBytes.copyOf(opened)) {
            return SUITE.open(dataKey, locked, contextOf(vault, key.name()));
        }
    }

    /** The person gave the vault code a name. */
    public static void nameTheCode(Tx tx, String label) {
        VaultRef vault = new VaultDao().mine(tx).orElseThrow();
        MethodId code = codeOf(tx, vault);
        UnlockMethodContentV1 content =
                new UnlockMethodContentV1(Optional.of(label), Optional.empty());
        byte[] locked = lockNew(tx, vault, new UnlockMethodFormat(), code.value(), content);
        if (!METHODS.saveContent(tx, vault, code, locked)) {
            throw new IllegalStateException("The method did not get its name");
        }
    }

    /** Adds the data key of a record that the test locks itself. */
    public static void addDataKey(Tx tx, VaultRef vault, DataKeyName name, KeyBytes dataKey) {
        add(tx, vault, VAULT_KEY, name, dataKey);
    }

    private static void add(
            Tx tx, VaultRef vault, KeyBytes vaultKey, DataKeyName name, KeyBytes dataKey) {
        LockContext ofKey = contextOfKey(vault, name, vault.epoch());
        new DataKeyDao().add(tx, vault, name, SUITE.lock(vaultKey, dataKey.copy(), ofKey));
    }

    private static LockContext contextOfKey(VaultRef vault, DataKeyName name, int epoch) {
        return new LockContext.DataKey(
                vault.id().value(),
                name.recordType(),
                name.recordId(),
                name.part(),
                name.version(),
                epoch);
    }

    /**
     * A vault that opens, with an unlock that waits for {@link #CODE_KEY}. The keys of the vault
     * are new, so an older check of this user passes no more.
     */
    public static UUID startUnlock(Tx tx, String sid) {
        put(tx, VAULT_KEY);
        VaultRef vault = new VaultDao().mine(tx).orElseThrow();
        MethodId code = codeOf(tx, vault);
        CheckId id = new CheckId(UUID.randomUUID());
        new UnlockCheckDao().add(tx, vault, id, sid, CheckPurpose.UNLOCK, code, UnlockCheck.LIFE);
        return id.value();
    }

    /** True when this unlock key opens the vault key at the method of this kind. */
    static boolean opens(Tx tx, MethodKind kind, String unlockKey) {
        VaultRef vault = new VaultDao().mine(tx).orElseThrow();
        StoredMethod method =
                METHODS.all(tx, vault).stream()
                        .filter(one -> one.kind() == kind)
                        .findFirst()
                        .orElseThrow();
        byte[] key = unlockKey.getBytes(StandardCharsets.US_ASCII);
        return VaultKeyTests.open(KeyBytes.copyOf(key), vault, method)
                .filter(VAULT_KEY::isSameAs)
                .isPresent();
    }

    /**
     * Opens the stored values as the unlock does. True when all give one vault key, and it is the
     * key of the check value.
     *
     * @param unlockKeys one for each method, in the order of the list
     */
    static boolean openTheSameVault(Tx tx, String... unlockKeys) {
        VaultRow vault = new VaultDao().myRow(tx).orElseThrow();
        List<StoredMethod> methods = METHODS.all(tx, vault.ref());
        List<KeyBytes> opened = new ArrayList<>();
        for (int place = 0; place < unlockKeys.length; place++) {
            byte[] key = unlockKeys[place].getBytes(StandardCharsets.US_ASCII);
            VaultKeyTests.open(KeyBytes.copyOf(key), vault.ref(), methods.get(place))
                    .ifPresent(opened::add);
        }
        return opened.size() == methods.size()
                && opened.stream().allMatch(opened.getFirst()::isSameAs)
                && VaultKeyTests.pass(
                        opened.getFirst(),
                        vault,
                        methods,
                        new VaultDao().proof(tx, vault.ref()),
                        Optional.empty());
    }
}
