package docvault.service.document;

import docvault.crypto.PaddingFrame;
import docvault.service.db.Tx;
import docvault.service.deletion.DeletionTarget;
import docvault.service.deletion.Deletions;
import docvault.service.document.UploadContentV1.MediaType;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.session.OpenVault;
import docvault.service.session.RequestVault;
import docvault.service.storage.OriginalFiles;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.NewVersion;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Idempotency;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Takes the announcement of one file (docs/spec/05, section 3.3): an upload in RECEIVING and its
 * planned deletion. No background job can read the locked state, so without this plan nobody would
 * ever delete an upload whose content does not come.
 */
@Singleton
class Announcements {

    private static final UploadFormat UPLOAD = new UploadFormat();

    private final RequestVault vault;
    private final Idempotency idempotency;
    private final Vaults vaults;
    private final LockedRecords records;
    private final UploadDao uploads;
    private final DocumentDao documents;
    private final OriginalFiles files;
    private final Deletions deletions;
    private final UploadLimits limits;

    @Inject
    Announcements(
            RequestVault vault,
            Idempotency idempotency,
            Vaults vaults,
            LockedRecords records,
            UploadDao uploads,
            DocumentDao documents,
            OriginalFiles files,
            Deletions deletions,
            UploadLimits limits) {
        this.vault = vault;
        this.idempotency = idempotency;
        this.vaults = vaults;
        this.records = records;
        this.uploads = uploads;
        this.documents = documents;
        this.files = files;
        this.deletions = deletions;
        this.limits = limits;
    }

    /** A repeated request gives the upload as it is now, and counts nothing again. */
    UploadView announce(NewUpload wanted) {
        MediaType type = wanted.check(limits.maxBytes());
        UploadContentV1 content =
                announced(FileName.clean(wanted.name()), type, wanted.sizeBytes());
        return vault.with((tx, ref, open) ->
                idempotency.once(
                        tx,
                        id -> add(tx, ref, open, new UploadId(id), content),
                        id -> find(tx, ref, open, new UploadId(id))));
    }

    private UploadView add(
            Tx tx, VaultRef ref, OpenVault open, UploadId id, UploadContentV1 content) {
        requireRoom(tx, ref, content.trueBytes());
        records.write(
                tx,
                ref,
                open,
                new NewVersion<>(UPLOAD, id.value(), 1, content),
                locked -> {
                    uploads.add(tx, ref, id, locked);
                    return true;
                });
        deletions.plan(tx, ref, DeletionTarget.UPLOAD, id.value(), limits.unfinished());
        return find(tx, ref, open, id).orElseThrow();
    }

    /**
     * L13, L15 and L16. The lock comes before the first count: else two requests at the same time
     * would both see the last free place. Each announced file will be at least one document.
     */
    private void requireRoom(Tx tx, VaultRef ref, long newBytes) {
        if (!vaults.holdRow(tx, ref)) {
            throw new Refusal(ErrorCode.VAULT_LOCKED);
        }
        int receiving = deletions.planned(tx, ref, DeletionTarget.UPLOAD);
        if (receiving >= limits.maxFiles()) {
            throw new Refusal(ErrorCode.TOO_MANY_FILES);
        }
        boolean hasRoom =
                documents.count(tx, ref) + receiving < limits.maxDocuments()
                        && files.paddedBytes(tx, ref) + PaddingFrame.sizeFor(newBytes)
                                <= limits.maxVaultBytes();
        if (!hasRoom) {
            throw new Refusal(ErrorCode.VAULT_FULL);
        }
    }

    private Optional<UploadView> find(Tx tx, VaultRef ref, OpenVault open, UploadId id) {
        return uploads.one(tx, ref, id)
                .map(stored ->
                        UploadView.of(
                                stored,
                                records.open(open, UPLOAD, stored.record()),
                                documentsOf(tx, ref, id)));
    }

    private List<UUID> documentsOf(Tx tx, VaultRef ref, UploadId id) {
        return documents.ofUpload(tx, ref, id).stream()
                .map(document -> document.record().id())
                .toList();
    }

    private static UploadContentV1 announced(String name, MediaType type, long bytes) {
        return new UploadContentV1(
                name,
                type,
                bytes,
                Optional.empty(),
                Optional.empty(),
                ReadingState.RECEIVING,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of());
    }
}
