package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;

/** Opens and locks the content of the vault row: its name, its place and its persons. */
@Singleton
class VaultContents {

    private static final VaultFormat FORMAT = new VaultFormat();
    private static final VaultContentV1 NOTHING =
            new VaultContentV1(Optional.empty(), Optional.empty(), List.of());

    private final VaultDao vaults;
    private final LockedRecords records;

    @Inject
    VaultContents(VaultDao vaults, LockedRecords records) {
        this.vaults = vaults;
        this.records = records;
    }

    /** A vault in SETUP can have no content yet. Then nothing is in it. */
    VaultContentV1 open(Tx tx, VaultRef ref, OpenVault open) {
        return vaults.content(tx, ref)
                .map(record -> records.open(open, FORMAT, record))
                .orElse(NOTHING);
    }

    /** Writes an empty content when there is none. An ACTIVE vault always has one. */
    void addMissing(Tx tx, VaultRow vault, OpenVault open) {
        VaultRef ref = vault.ref();
        if (vaults.content(tx, ref).isEmpty()) {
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
     * Writes the next version with a new data key.
     *
     * @param vault its row is locked, and it has content
     */
    void replace(Tx tx, VaultRow vault, OpenVault open, VaultContentV1 next) {
        VaultRef ref = vault.ref();
        int seen = vault.version();
        require(
                records.write(
                        tx,
                        ref,
                        open,
                        new NewVersion<>(FORMAT, ref.id().value(), seen + 1, next),
                        locked -> vaults.saveNextContent(tx, ref, seen, locked)));
    }

    /** The row is locked, so only another epoch can stop the write. */
    private static void require(boolean isWritten) {
        if (!isWritten) {
            throw new Refusal(ErrorCode.KEY_CHANGE_RUNNING);
        }
    }
}
