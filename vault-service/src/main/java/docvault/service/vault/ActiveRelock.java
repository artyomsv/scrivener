package docvault.service.vault;

import docvault.service.accesslog.AccessAction;
import docvault.service.db.Tx;
import docvault.service.deletion.Deletions;
import docvault.service.log.AlarmKind;
import docvault.service.session.OpenVault;
import docvault.service.vault.MethodLists.OurList;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.KeyChangeDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;

/**
 * The start of a key change of an ACTIVE vault (docs/spec/01, section 16.1). It ends the methods
 * that must open nothing any more. The data keys of the records follow later in batches, and until
 * then the old vault key stays, locked with the new one.
 */
@Singleton
class ActiveRelock {

    /**
     * @param vault with its new epoch
     * @param alarms for the log, after the commit
     */
    record Started(VaultRef vault, List<AlarmKind> alarms) {}

    private final KeyChangeStart start;
    private final UnlockMethodDao methods;
    private final MethodLists lists;
    private final VaultContents contents;
    private final DataKeyDao dataKeys;
    private final KeyChangeDao changes;
    private final Deletions deletions;
    private final KeyChangeProof proof;

    @Inject
    ActiveRelock(
            KeyChangeStart start,
            UnlockMethodDao methods,
            MethodLists lists,
            VaultContents contents,
            DataKeyDao dataKeys,
            KeyChangeDao changes,
            Deletions deletions,
            KeyChangeProof proof) {
        this.start = start;
        this.methods = methods;
        this.lists = lists;
        this.contents = contents;
        this.dataKeys = dataKeys;
        this.changes = changes;
        this.deletions = deletions;
        this.proof = proof;
    }

    /**
     * Removes each method that is not ACTIVE. The caller has used the check and holds the row of
     * the vault. Each refusal must roll all back.
     *
     * @param tested the method that becomes ACTIVE in place of the one of its kind
     */
    Started run(Tx tx, VaultRow vault, Optional<MethodId> tested, OpenVault old, OpenVault next) {
        start.requireNone(tx, vault.ref());
        OurList list =
                lists.check(tx, vault, methods.all(tx, vault.ref()), old)
                        .orElseThrow(() -> new Refusal(ErrorCode.METHOD_LIST_DAMAGED));
        boolean hasLostRows = dataKeys.hasOlder(tx, vault.ref(), vault.ref().epoch());
        start.add(tx, AccessAction.KEY_CHANGE_STARTED);
        OurList staying = changeMethods(tx, list, tested);
        VaultRow current = start.nextEpoch(tx, vault.ref());
        VaultRef ref = current.ref();
        OurList sealed = start.sealAgain(tx, staying, current, next);
        changes.keepOldKey(tx, ref, next.lockOldKey(old));
        contents.lockAgain(tx, current, old, next);
        lists.save(tx, sealed, next);
        changes.start(tx, ref, KeyChangeKind.RELOCK, dataKeys.countOld(tx, ref));
        proof.require(tx, sealed, old, next);
        if (hasLostRows) {
            start.add(tx, AccessAction.SECURITY_ALARM);
        }
        return new Started(ref, hasLostRows ? List.of(AlarmKind.OLD_ROW_UNREADABLE) : List.of());
    }

    /** The old method goes first, because the database permits one ACTIVE method of a kind. */
    private OurList changeMethods(Tx tx, OurList list, Optional<MethodId> tested) {
        VaultRef vault = list.vault().ref();
        OurList staying = MethodRules.staying(list, tested);
        for (StoredMethod method : list.methods()) {
            if (staying.methods().stream().noneMatch(one -> one.id().equals(method.id()))) {
                start.remove(tx, vault, method);
                if (method.sealedVaultKey().isPresent()) {
                    // A backup still has its sealed key, and its paper can exist.
                    deletions.methodGoes(tx, vault, method.id().value());
                }
            }
        }
        if (tested.isPresent() && !methods.activate(tx, vault, tested.get())) {
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        }
        return staying;
    }

    /** Which methods open the vault after the change. It reads no database. */
    static final class MethodRules {

        private MethodRules() {}

        /**
         * Each kind that had an ACTIVE method has exactly one after it, and at least one method
         * stays. Else the user could lose the vault.
         */
        static OurList staying(OurList list, Optional<MethodId> tested) {
            OurList changed = tested.map(list::replacedBy).orElse(list).onlyActive();
            boolean isRight = !changed.methods().isEmpty();
            for (MethodKind kind : MethodKind.values()) {
                long count = changed.methods().stream().filter(one -> one.kind() == kind).count();
                isRight &= count == 1 || (count == 0 && !list.hasActive(kind));
            }
            if (!isRight) {
                throw new Refusal(ErrorCode.INTERNAL_ERROR);
            }
            return changed;
        }
    }
}
