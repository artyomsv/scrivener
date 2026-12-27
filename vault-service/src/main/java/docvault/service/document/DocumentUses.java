package docvault.service.document;

import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.dao.VaultRef;
import java.util.Set;

/**
 * A feature with frozen returns that name a document. It has one bean of this type, and the
 * deletion asks all of them (docs/spec/05, section 19.2). No feature has one yet.
 *
 * <p>The caller holds the row of the vault. The one who builds the freeze must take this row too,
 * before it reads the documents. Else a new frozen return can come between the answer and the
 * deletion.
 */
public interface DocumentUses {

    /** True when a frozen return uses one of these documents. */
    boolean isAnyFrozen(Tx tx, VaultRef vault, OpenVault open, Set<DocumentId> documents);
}
