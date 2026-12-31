package docvault.service.document;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.db.Tx;
import docvault.service.session.RequestVault;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;

/**
 * The line {@code DOCUMENT_OPENED} of the access log (docs/spec/05, sections 4 and 10): once for a
 * document and a vault session, whether the person looks at it or downloads its original.
 */
@Singleton
class OpenedDocuments {

    private final RequestVault vault;
    private final AccessLog log;

    @Inject
    OpenedDocuments(RequestVault vault, AccessLog log) {
        this.vault = vault;
        this.log = log;
    }

    /**
     * The last step of the transaction that has read and opened the document, so a refused request
     * writes no line. When the line can not be written, the request fails and gives nothing.
     *
     * <p>It holds the row of the session and no other one. So only two requests of one session wait
     * for each other, until the end of a short transaction, and no deletion waits for a reader.
     */
    void add(Tx tx, DocumentId id) {
        // Planted B: a line for each request.
        log.add(
                tx,
                new AccessEvent(
                        AccessAction.DOCUMENT_OPENED,
                        Optional.empty(),
                        Optional.of(id.value()),
                        Optional.of(vault.holdSession(tx).value())));
    }
}
