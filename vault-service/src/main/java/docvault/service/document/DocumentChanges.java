package docvault.service.document;

import docvault.service.db.Tx;
import docvault.service.document.dao.DocumentDao;
import docvault.service.session.OpenVault;
import docvault.service.session.RequestVault;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.NewVersion;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/** What a person changes at a document (docs/spec/05, section 8). */
@Singleton
class DocumentChanges {

    private static final DocumentFormat DOCUMENT = new DocumentFormat();

    private final RequestVault vault;
    private final Vaults vaults;
    private final LockedRecords records;
    private final DocumentDao documents;
    private final DocumentViews views;

    @Inject
    DocumentChanges(
            RequestVault vault,
            Vaults vaults,
            LockedRecords records,
            DocumentDao documents,
            DocumentViews views) {
        this.vault = vault;
        this.vaults = vaults;
        this.records = records;
        this.documents = documents;
        this.views = views;
    }

    /** Changes the document, or nothing when it has another version now. */
    DocumentView change(DocumentId id, DocumentChange wanted) {
        String name = wanted.checkedName();
        return vault.with((tx, ref, open) -> {
            // Before the document is read. A second change waits here and then sees the version of
            // the first one, and a deletion takes the vault first too (docs/spec/02, rule R4).
            if (!vaults.holdRow(tx, ref)) {
                throw new Refusal(ErrorCode.VAULT_LOCKED);
            }
            LockedDocument stored =
                    documents.one(tx, ref, id).orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
            // Before the content is opened: a person with an old page reads the document again.
            if (stored.record().version() != wanted.version()) {
                throw new Refusal(ErrorCode.VERSION_CONFLICT);
            }
            DocumentContentV1 now = views.content(open, stored);
            write(tx, ref, open, stored, now.withNameOfAPerson(name));
            return views.find(tx, ref, open, id).orElseThrow();
        });
    }

    private void write(
            Tx tx, VaultRef ref, OpenVault open, LockedDocument stored, DocumentContentV1 next) {
        DocumentId id = new DocumentId(stored.record().id());
        int seen = stored.record().version();
        records.write(
                tx,
                ref,
                open,
                new NewVersion<>(DOCUMENT, id.value(), seen + 1, next),
                locked -> {
                    documents.update(tx, ref, id, seen, locked);
                    return true;
                });
    }
}
