package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.vault.Decision.Permitted;
import docvault.service.vault.Decision.Refused;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;

/** Writes the row of a new method, after the unfinished one of its kind is gone. */
@Singleton
class NewMethodRows {

    /** Takes the unfinished method away. */
    @FunctionalInterface
    interface Removal {
        void in(Tx tx, VaultRow vault, StoredMethod unfinished);
    }

    private final VaultDao vaults;
    private final UnlockMethodDao methods;
    private final MethodLabels labels;

    @Inject
    NewMethodRows(VaultDao vaults, UnlockMethodDao methods, MethodLabels labels) {
        this.vaults = vaults;
        this.methods = methods;
        this.labels = labels;
    }

    /**
     * True when an enrolled method goes away. False also for a request that the rules refuse: the
     * next transaction gives the reason.
     */
    boolean needNewKey(Tx tx, NewMethod wanted) {
        Optional<VaultRow> vault = vaults.myRow(tx).filter(row -> row.state() == VaultState.SETUP);
        return vault.isPresent()
                && decide(tx, vault.get(), wanted)
                        instanceof Permitted<Optional<StoredMethod>>(Optional<StoredMethod> old)
                && old.filter(NewMethodRules::needsNewKey).isPresent();
    }

    private VaultRow lock(Tx tx) {
        return vaults.lockMyRow(tx).orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
    }

    /**
     * The vault whose session was checked. A restart of the set-up can have put a new vault in its
     * place since then.
     */
    void lock(Tx tx, VaultRef checked) {
        if (!lock(tx).ref().id().equals(checked.id())) {
            throw new Refusal(ErrorCode.NOT_FOUND);
        }
    }

    StoredMethod add(Tx tx, MethodId id, NewMethod wanted, Removal removal) {
        // Two requests at the same time must not both see the methods of before.
        VaultRow vault = lock(tx);
        if (vault.state() != VaultState.SETUP) {
            // The end of a replacement does not exist yet, so nobody starts one.
            throw new Refusal(ErrorCode.FRESH_CHECK_REQUIRED);
        }
        switch (decide(tx, vault, wanted)) {
            case Permitted<Optional<StoredMethod>>(Optional<StoredMethod> old) ->
                    old.ifPresent(unfinished -> removal.in(tx, vault, unfinished));
            case Refused<Optional<StoredMethod>>(ErrorCode code) -> throw new Refusal(code);
        }
        methods.add(tx, vault.ref(), id, wanted.kind());
        return find(tx, id).orElseThrow();
    }

    private Decision<Optional<StoredMethod>> decide(Tx tx, VaultRow vault, NewMethod wanted) {
        return NewMethodRules.unfinished(
                wanted.kind(),
                Optional.ofNullable(wanted.replaces()).map(MethodId::new),
                methods.all(tx, vault.ref()));
    }

    /** The removal of a method that opens nothing. */
    void removeUntested(Tx tx, VaultRow vault, StoredMethod unfinished) {
        if (NewMethodRules.needsNewKey(unfinished)) {
            // Another request has enrolled it a moment ago.
            throw new Refusal(ErrorCode.FRESH_CHECK_REQUIRED);
        }
        methods.delete(tx, vault.ref(), unfinished.id());
        labels.deleteKey(tx, vault.ref(), unfinished.id());
    }

    Optional<StoredMethod> find(Tx tx, MethodId id) {
        return all(tx).stream().filter(method -> method.id().equals(id)).findFirst();
    }

    /** All methods of the own vault. */
    List<StoredMethod> all(Tx tx) {
        return vaults.mine(tx).map(vault -> methods.all(tx, vault)).orElse(List.of());
    }
}
