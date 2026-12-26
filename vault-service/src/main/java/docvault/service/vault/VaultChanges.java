package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.session.RequestVault;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Changes the name, the place and the persons of the open vault. */
@Singleton
class VaultChanges {

    private final RequestVault request;
    private final VaultDao vaults;
    private final VaultContents contents;
    private final MyVault views;
    private final Instance<PersonUses> uses;

    @Inject
    VaultChanges(
            RequestVault request,
            VaultDao vaults,
            VaultContents contents,
            MyVault views,
            @Any Instance<PersonUses> uses) {
        this.request = request;
        this.vaults = vaults;
        this.contents = contents;
        this.views = views;
        this.uses = uses;
    }

    VaultView change(VaultChange wanted) {
        wanted.check();
        return request.with((tx, ref, open) -> {
            change(tx, ref, open, wanted);
            return views.open(tx, ref, open);
        });
    }

    private void change(Tx tx, VaultRef ref, OpenVault open, VaultChange wanted) {
        // One change after the other. The second one then sees the version of the first one. With a
        // new vault key in between, this open vault opens nothing (docs/spec/02, rule R4).
        VaultRow vault =
                vaults.lockMyRow(tx)
                        .filter(row -> row.ref().id().equals(ref.id()))
                        .filter(row -> row.ref().epoch() == ref.epoch())
                        .orElseThrow(() -> new Refusal(ErrorCode.VAULT_LOCKED));
        if (vault.version() != wanted.version()) {
            throw new Refusal(ErrorCode.VERSION_CONFLICT);
        }
        contents.change(
                tx,
                vault,
                open,
                now -> {
                    VaultContentV1 next = wanted.after(now);
                    requireUnused(tx, ref, open, removed(now, next));
                    return next;
                });
    }

    private static Set<UUID> removed(VaultContentV1 now, VaultContentV1 next) {
        Set<UUID> removed = new HashSet<>(now.personIds());
        removed.removeAll(next.personIds());
        return removed;
    }

    /** Else a record would name a person whom nobody can see any more. */
    private void requireUnused(Tx tx, VaultRef ref, OpenVault open, Set<UUID> removed) {
        if (!removed.isEmpty()
                && uses.stream().anyMatch(use -> use.isAnyUsed(tx, ref, open, removed))) {
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        }
    }
}
