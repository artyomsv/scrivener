package docvault.service.vault;

import docvault.crypto.ContentPart;
import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.MethodList;
import docvault.crypto.NotOpened;
import docvault.crypto.SealContext;
import docvault.crypto.SealKeyPair;
import docvault.crypto.Suite1;
import docvault.service.vault.dao.VaultProof;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * What an unlock key opens, and whether the opened vault is the right one (docs/spec/01, sections
 * 6.2 and 8.3, steps 6 and 7). It reads no database.
 */
final class VaultKeyTests {

    private static final Suite1 SUITE = new Suite1();
    private static final int KEY_SIZE = 32;

    private VaultKeyTests() {}

    /** Step 6. Empty for a wrong unlock key. The caller closes both keys. */
    static Optional<KeyBytes> open(KeyBytes unlockKey, VaultRef vault, StoredMethod method) {
        SealedVaultKey stored = method.sealedVaultKey().orElseThrow();
        try (SealKeyPair pair =
                SUITE.methodKeyPair(unlockKey, vault.id().value(), method.id().value())) {
            if (!Arrays.equals(pair.publicKey(), stored.publicKey())) {
                return Optional.empty();
            }
            SealContext.Method bound =
                    new SealContext.Method(vault.id().value(), method.id().value(), stored.epoch());
            return keyOf(SUITE.unseal(pair, stored.sealedKey(), bound));
        } catch (NotOpened e) {
            return Optional.empty();
        }
    }

    /** Everybody can seal something of another size to a public key. */
    private static Optional<KeyBytes> keyOf(byte[] opened) {
        try {
            return opened.length == KEY_SIZE
                    ? Optional.of(KeyBytes.copyOf(opened))
                    : Optional.empty();
        } finally {
            Arrays.fill(opened, (byte) 0);
        }
    }

    /** The name of the data key for the content of the vault row. */
    static DataKeyName contentOf(VaultRow vault) {
        return new DataKeyName(
                new VaultFormat().recordType(),
                vault.ref().id().value(),
                ContentPart.CONTENT,
                vault.version());
    }

    /**
     * Step 7: the service wrote the list of the methods, and the content of the vault row opens. A
     * vault in SETUP can have no content yet.
     *
     * @param contentKey the row of {@link #contentOf}
     */
    static boolean pass(
            KeyBytes vaultKey,
            VaultRow vault,
            List<StoredMethod> methods,
            VaultProof proof,
            Optional<LockedDataKey> contentKey) {
        boolean isOurList =
                proof.methodListCheck()
                        .filter(check ->
                                SUITE.isMethodListCheck(vaultKey, listOf(vault, methods), check))
                        .isPresent();
        if (!isOurList) {
            return false;
        }
        return proof.lockedContent()
                .map(content ->
                        contentKey.filter(row -> opens(vaultKey, vault, content, row)).isPresent())
                .orElse(vault.state() == VaultState.SETUP);
    }

    /** An UNTESTED method has no key, so it is not in the list. */
    static MethodList listOf(VaultRow vault, List<StoredMethod> methods) {
        return new MethodList(
                vault.ref().id().value(),
                vault.ref().epoch(),
                methods.stream()
                        .filter(method -> method.state() != MethodState.UNTESTED)
                        .map(VaultKeyTests::entry)
                        .toList());
    }

    private static MethodList.Method entry(StoredMethod method) {
        SealedVaultKey stored = method.sealedVaultKey().orElseThrow();
        return new MethodList.Method(
                method.id().value(),
                MethodList.Kind.valueOf(method.kind().name()),
                MethodList.State.valueOf(method.state().name()),
                stored.publicKey(),
                stored.epoch());
    }

    private static boolean opens(
            KeyBytes vaultKey, VaultRow vault, byte[] content, LockedDataKey row) {
        DataKeyName name = row.name();
        LockContext.DataKey ofKey =
                new LockContext.DataKey(
                        vault.ref().id().value(),
                        name.recordType(),
                        name.recordId(),
                        name.part(),
                        name.version(),
                        row.epoch());
        LockContext.Content ofContent =
                new LockContext.Content(
                        vault.ref().id().value(),
                        name.recordType(),
                        name.recordId(),
                        name.part(),
                        name.version());
        try {
            Optional<KeyBytes> dataKey = keyOf(SUITE.open(vaultKey, row.lockedKey(), ofKey));
            if (dataKey.isEmpty()) {
                return false;
            }
            try (KeyBytes key = dataKey.get()) {
                Arrays.fill(SUITE.open(key, content, ofContent), (byte) 0);
                return true;
            }
        } catch (NotOpened e) {
            return false;
        }
    }
}
