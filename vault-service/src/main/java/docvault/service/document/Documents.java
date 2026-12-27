package docvault.service.document;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.document.dao.DocumentDao;
import docvault.service.session.RequestVault;
import docvault.service.web.ErrorCode;
import docvault.service.web.Page;
import docvault.service.web.PageParams;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;

/** The documents of the open vault (docs/spec/05, section 13). */
@Singleton
class Documents {

    private final RequestVault vault;
    private final DocumentDao documents;
    private final DocumentViews views;
    private final AccessLog log;

    @Inject
    Documents(RequestVault vault, DocumentDao documents, DocumentViews views, AccessLog log) {
        this.vault = vault;
        this.documents = documents;
        this.views = views;
        this.log = log;
    }

    Page<DocumentView> list(PageParams params) {
        return vault.with((tx, ref, open) ->
                Page.of(
                        params,
                        views.page(tx, ref, open, params),
                        Math.min(params.limit(), documents.count(tx, ref))));
    }

    /** The log gets a line only for a document that was really opened. */
    DocumentView read(DocumentId id) {
        return vault.with((tx, ref, open) -> {
            DocumentView view =
                    views.find(tx, ref, open, id)
                            .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
            log.addOnce(
                    tx,
                    new AccessEvent(
                            AccessAction.DOCUMENT_OPENED,
                            Optional.empty(),
                            Optional.of(id.value()),
                            Optional.of(vault.holdSession(tx).value())));
            return view;
        });
    }
}
