package docvault.service.document;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.db.Tx;
import docvault.service.deletion.DeletionTarget;
import docvault.service.deletion.Deletions;
import docvault.service.deletion.RowsGone;
import docvault.service.document.dao.RowDeletionDao;
import docvault.service.session.OpenVault;
import docvault.service.session.RequestVault;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.enterprise.event.Event;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * A person deletes a document or an upload (docs/spec/05, section 19.2). One transaction takes the
 * keys and the rows. The files and the entry in the delete list follow in {@code DeletionRun}, so
 * no request waits for S3. It opens no record that goes: a damaged one can be deleted too.
 */
@Singleton
class DocumentDeletion {

    private final RequestVault vault;
    private final Vaults vaults;
    private final docvault.service.document.dao.UploadDao uploads;
    private final docvault.service.document.dao.DocumentDao documents;
    private final docvault.service.vault.LockedRecords records;
    private final RowDeletion rows;
    private final RowDeletionDao dao;
    private final Deletions deletions;
    private final Instance<DocumentUses> uses;
    private final AccessLog log;
    private final Event<RowsGone> gone;

    @Inject
    DocumentDeletion(
            RequestVault vault,
            Vaults vaults,
            docvault.service.document.dao.UploadDao uploads,
            docvault.service.document.dao.DocumentDao documents,
            docvault.service.vault.LockedRecords records,
            RowDeletion rows,
            RowDeletionDao dao,
            Deletions deletions,
            @Any Instance<DocumentUses> uses,
            AccessLog log,
            Event<RowsGone> gone) {
        this.vault = vault;
        this.vaults = vaults;
        this.uploads = uploads;
        this.documents = documents;
        this.records = records;
        this.rows = rows;
        this.dao = dao;
        this.deletions = deletions;
        this.uses = uses;
        this.log = log;
        this.gone = gone;
    }

    /** With its last document an upload goes too. */
    void delete(DocumentId id, SeenDocument seen) {
        vault.with((tx, ref, open) -> {
            hold(tx, ref);
            rows.lock(tx, ref, id);
            uploads.one(
                            tx,
                            ref,
                            dao.uploadOf(tx, ref, id)
                                    .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND)))
                    .ifPresent(found -> records.open(open, new UploadFormat(), found.record()));
            documents
                    .one(tx, ref, id)
                    .ifPresent(found -> records.open(open, new DocumentFormat(), found.record()));
            List<UUID> all =
                    dao.uploadOf(tx, ref, id)
                            .map(upload -> dao.documentsOf(tx, ref, upload))
                            .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
            boolean isLast = all.size() == 1;
            requireSeen(
                    (seen.isFrozenConfirmed()
                                    || dao.versionOf(tx, ref, id)
                                            .equals(Optional.of(seen.version())))
                            && isLast == seen.isLast());
            requireNotFrozen(tx, ref, open, List.of(id.value()), seen.isFrozenConfirmed());
            Optional<UploadId> upload = rows.delete(tx, ref, id);
            log(tx, List.of(id.value()));
            deletions.rowsGo(tx, ref, DeletionTarget.DOCUMENT, id.value());
            upload.ifPresent(
                    last -> deletions.rowsGo(tx, ref, DeletionTarget.UPLOAD, last.value()));
            return id;
        });
        gone.fire(new RowsGone());
    }

    void delete(UploadId id, SeenUpload seen) {
        vault.with((tx, ref, open) -> {
            hold(tx, ref);
            rows.lock(tx, ref, id);
            int version =
                    dao.versionOf(tx, ref, id).orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
            List<UUID> all = dao.documentsOf(tx, ref, id);
            requireSeen(version > 0 && all.size() == seen.documents());
            requireNotFrozen(tx, ref, open, all, seen.isFrozenConfirmed());
            rows.delete(tx, ref, id);
            log(tx, all.subList(0, Math.min(1, all.size())));
            // Its entry in the delete list takes all its documents along.
            deletions.rowsGo(tx, ref, DeletionTarget.UPLOAD, id.value());
            return id;
        });
    }

    /** Rule R4. After a new vault key the open vault of this request can open nothing. */
    private void hold(Tx tx, VaultRef ref) {
        if (!vaults.holdRow(tx, ref)) {
            throw new Refusal(ErrorCode.VAULT_LOCKED);
        }
    }

    private static void requireSeen(boolean isTheSame) {
        if (!isTheSame) {
            throw new Refusal(ErrorCode.VERSION_CONFLICT);
        }
    }

    private void requireNotFrozen(
            Tx tx, VaultRef ref, OpenVault open, List<UUID> documents, boolean isConfirmed) {
        if (isConfirmed || documents.isEmpty()) {
            return;
        }
        Set<DocumentId> ids =
                documents.stream().map(DocumentId::new).collect(Collectors.toUnmodifiableSet());
        if (uses.stream().anyMatch(use -> use.isAnyFrozen(tx, ref, open, ids))) {
            throw new Refusal(ErrorCode.USED_IN_FROZEN_RETURN);
        }
    }

    /** An upload without a document was never a document of the person, so it gets no line. */
    private void log(Tx tx, List<UUID> documents) {
        for (UUID document : documents) {
            log.add(tx, AccessEvent.of(AccessAction.DOCUMENT_DELETED, document));
        }
    }
}
