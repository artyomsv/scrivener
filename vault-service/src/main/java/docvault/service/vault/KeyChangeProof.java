package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.MethodLists.OurList;
import docvault.service.vault.dao.KeyChangeDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Arrays;
import java.util.List;

/**
 * Reads from the database what a key change has written, before the commit (docs/spec/01, section
 * 16.1). After the commit, the old methods are gone, and a fault would close the vault for ever.
 */
@Singleton
class KeyChangeProof {

    private final VaultDao vaults;
    private final UnlockMethodDao methods;
    private final MethodLists lists;
    private final VaultContents contents;
    private final KeyChangeDao changes;

    @Inject
    KeyChangeProof(
            VaultDao vaults,
            UnlockMethodDao methods,
            MethodLists lists,
            VaultContents contents,
            KeyChangeDao changes) {
        this.vaults = vaults;
        this.methods = methods;
        this.lists = lists;
        this.contents = contents;
        this.changes = changes;
    }

    /**
     * One difference rolls all back, and the old key works as before. It cannot prove that the
     * holder of a secret gets the new key: only the check of a method has its secret.
     *
     * @param written the methods that stay, with their new sealed keys
     */
    void require(Tx tx, OurList written, OpenVault old, OpenVault next) {
        VaultRef vault = written.vault().ref();
        List<StoredMethod> read = methods.all(tx, vault);
        boolean isRight =
                vaults.myRow(tx).filter(row -> isSame(row, written.vault())).isPresent()
                        && hasTheSameKeys(written.methods(), read)
                        && lists.check(tx, written.vault(), read, next).isPresent()
                        && contents.isThereAndWhole(tx, vault, next)
                        && hasOldKey(tx, vault, old, next);
        if (!isRight) {
            throw new Refusal(ErrorCode.INTERNAL_ERROR);
        }
    }

    /** A VaultRef has no equals. */
    private static boolean isSame(VaultRow read, VaultRow written) {
        return read.ref().id().equals(written.ref().id())
                && read.ref().epoch() == written.ref().epoch()
                && read.state() == written.state()
                && read.version() == written.version();
    }

    /** The check value covers the public keys and the epochs, but not the sealed bytes. */
    private static boolean hasTheSameKeys(List<StoredMethod> written, List<StoredMethod> read) {
        return written.size() == read.size()
                && written.stream()
                        .allMatch(method ->
                                read.stream()
                                        .filter(one -> one.id().equals(method.id()))
                                        .anyMatch(
                                                one -> Arrays.equals(sealed(one), sealed(method))));
    }

    private static byte[] sealed(StoredMethod method) {
        return method.sealedVaultKey().map(SealedVaultKey::sealedKey).orElse(null);
    }

    private boolean hasOldKey(Tx tx, VaultRef vault, OpenVault old, OpenVault next) {
        List<OldVaultKey> rows = changes.oldKeys(tx, vault);
        return rows.size() == 1
                && rows.getFirst().newEpoch() == vault.epoch()
                && rows.getFirst().oldEpoch() == old.epoch()
                && next.opensOldKey(old, rows.getFirst().lockedKey());
    }
}
