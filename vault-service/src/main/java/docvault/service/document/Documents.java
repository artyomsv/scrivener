package docvault.service.document;

import docvault.service.document.dao.DocumentDao;
import docvault.service.session.RequestVault;
import docvault.service.web.ErrorCode;
import docvault.service.web.Page;
import docvault.service.web.PageParams;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/** The documents of the open vault (docs/spec/05, section 13). */
@Singleton
class Documents {

    private final RequestVault vault;
    private final DocumentDao documents;
    private final DocumentViews views;
    private final OpenedDocuments opened;

    @Inject
    Documents(
            RequestVault vault,
            DocumentDao documents,
            DocumentViews views,
            OpenedDocuments opened) {
        this.vault = vault;
        this.documents = documents;
        this.views = views;
        this.opened = opened;
    }

    Page<DocumentView> list(PageParams params) {
        return vault.with((tx, ref, open) ->
                Page.of(params, views.page(tx, ref, open, params), documents.count(tx, ref)));
    }

    /** The log gets a line only for a document that was really opened. */
    DocumentView read(DocumentId id) {
        return vault.with((tx, ref, open) -> {
            DocumentView view =
                    views.find(tx, ref, open, id)
                            .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
            opened.add(tx, id);
            return view;
        });
    }
}
