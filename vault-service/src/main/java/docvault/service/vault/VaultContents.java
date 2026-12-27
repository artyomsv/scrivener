package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/** Opens and locks the content of the vault row: its name, its place and its persons. */
@Singleton
class VaultContents {

    private static final VaultFormat FORMAT = new VaultFormat();
    private static final VaultContentV1 NOTHING =
            new VaultContentV1(Optional.empty(), Optional.empty(), List.of());

    private final VaultDao vaults;
    private final LockedRecords records;
    private final DataKeyDao dataKeys;

    @Inject
    VaultContents(VaultDao vaults, LockedRecords records, DataKeyDao dataKeys) {
        this.vaults = vaults;
        this.records = records;
        this.dataKeys = dataKeys;
    }

    /**
     * Empty when the content or its data key is damaged. A vault in SETUP can have no content yet.
     * Then nothing is in it. A format of a newer build is no damage: nobody may write over it.
     */
    Optional<VaultContentV1> open(Tx tx, VaultRef ref, OpenVault open) {
        return isThere(tx, ref)
                ? vaults.content(tx, ref)
                        .flatMap(record -> records.openIfWhole(open, FORMAT, record))
                : Optional.of(NOTHING);
    }

    boolean isThereAndWhole(Tx tx, VaultRef ref, OpenVault open) {
        return isThere(tx, ref) && open(tx, ref, open).isPresent();
    }

    /**
     * Gives the data key of the content the new vault key at once, because each unlock tests that
     * the content opens. A damaged content stops the key change: only the user can write it again.
     *
     * @param current the vault with its new epoch
     */
    void lockAgain(Tx tx, VaultRow current, OpenVault old, OpenVault next) {
        VaultRef ref = current.ref();
        Optional<LockedDataKey> row =
                dataKeys.one(tx, ref, VaultKeyTests.contentOf(current))
                        .filter(key -> isThereAndWhole(tx, ref, old));
        if (row.isEmpty()) {
            throw new Refusal(ErrorCode.VAULT_CONTENT_DAMAGED);
        }
        dataKeys.lockAgain(tx, ref, List.of(next.lockAgain(row.get(), old)));
    }

    private boolean isThere(Tx tx, VaultRef ref) {
        return vaults.proof(tx, ref).lockedContent().isPresent();
    }

    /** Writes an empty content when there is none. An ACTIVE vault always has one. */
    void addMissing(Tx tx, VaultRow vault, OpenVault open) {
        VaultRef ref = vault.ref();
        if (!isThere(tx, ref)) {
            require(
                    records.write(
                            tx,
                            ref,
                            open,
                            new NewVersion<>(FORMAT, ref.id().value(), vault.version(), NOTHING),
                            locked -> vaults.saveContent(tx, ref, locked)));
        }
    }

    /**
     * Changes the content and writes it as the next version with a new data key. It works also when
     * the old content is damaged, because nothing else can repair it. Nothing of the old one stays
     * then.
     *
     * @param vault its row is locked, and it has the epoch of the open vault
     * @param change gives the new content for the one of now
     */
    void change(Tx tx, VaultRow vault, OpenVault open, UnaryOperator<VaultContentV1> change) {
        addMissing(tx, vault, open);
        VaultRef ref = vault.ref();
        int seen = vault.version();
        Optional<VaultContentV1> now = open(tx, ref, open);
        NewVersion<VaultContentV1> next =
                new NewVersion<>(
                        FORMAT, ref.id().value(), seen + 1, change.apply(now.orElse(NOTHING)));
        Predicate<byte[]> row = locked -> vaults.saveNextContent(tx, ref, seen, locked);
        require(
                now.isPresent()
                        ? records.write(tx, ref, open, next, row)
                        : records.writeAgain(tx, ref, open, next, row));
    }

    /** The caller holds the row and has compared its epoch, so this is only the second wall. */
    private static void require(boolean isWritten) {
        if (!isWritten) {
            throw new Refusal(ErrorCode.KEY_CHANGE_RUNNING);
        }
    }
}
