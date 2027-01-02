package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.deletion.Deletions;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The unlock methods that their user had removed before a restore brought them back (docs/spec/01,
 * section 6.2). Somebody else may know such a code. But it can be the only one that still opens the
 * papers: the newer one is not in the backup, or it is there as ENROLLED and opens nothing yet. So
 * it is refused only while another method of the vault can open it. Nothing is deleted here, so a
 * refusal can always be taken back.
 */
@Singleton
class RestoredMethods {

    private final Deletions deletions;

    @Inject
    RestoredMethods(Deletions deletions) {
        this.deletions = deletions;
    }

    /**
     * Only the old methods of this vault, in a transaction of its user.
     *
     * @param all each method of the vault
     */
    Map<MethodId, RestoredUse> of(Tx tx, VaultRef vault, List<StoredMethod> all) {
        return usesOf(deletions.methodsOfARestore(tx, vault), all);
    }

    /** A method that is not ACTIVE needs an open vault, so without it nobody is locked out. */
    static Map<MethodId, RestoredUse> usesOf(Set<UUID> old, List<StoredMethod> all) {
        boolean hasAnother =
                all.stream()
                        .anyMatch(method ->
                                method.state() == MethodState.ACTIVE
                                        && !old.contains(method.id().value()));
        Map<MethodId, RestoredUse> uses = new HashMap<>();
        for (StoredMethod method : all) {
            if (old.contains(method.id().value())) {
                boolean isPermitted = method.state() == MethodState.ACTIVE && !hasAnother;
                uses.put(method.id(), isPermitted ? RestoredUse.PERMITTED : RestoredUse.REFUSED);
            }
        }
        return uses;
    }
}
