package docvault.service.document;

import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Singleton;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Stands for the feature whose frozen returns name these documents. */
@Singleton
public class TestDocumentUses implements DocumentUses {

    final Set<UUID> frozen = ConcurrentHashMap.newKeySet();

    @Override
    public boolean isAnyFrozen(Tx tx, VaultRef vault, OpenVault open, Set<DocumentId> documents) {
        return documents.stream().map(DocumentId::value).anyMatch(frozen::contains);
    }
}
