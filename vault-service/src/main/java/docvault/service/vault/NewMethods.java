package docvault.service.vault;

import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.vault.Decision.Permitted;
import docvault.service.vault.Decision.Refused;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Idempotency;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;

/**
 * Stores a vault code or a recovery key before it has a key (docs/spec/01, section 9). It opens
 * nothing until a check brings its unlock key.
 */
@Singleton
class NewMethods {

    private final Sql sql;
    private final Idempotency idempotency;
    private final VaultDao vaults;
    private final UnlockMethodDao methods;

    @Inject
    NewMethods(Sql sql, Idempotency idempotency, VaultDao vaults, UnlockMethodDao methods) {
        this.sql = sql;
        this.idempotency = idempotency;
        this.vaults = vaults;
        this.methods = methods;
    }

    /** An UNTESTED method. A repeated request gives the method as it is now. */
    MethodView add(NewMethod wanted) {
        return sql.asUser(tx ->
                idempotency.once(
                        tx,
                        id -> add(tx, new MethodId(id), wanted),
                        id ->
                                vaults.myRow(tx)
                                        .flatMap(vault -> find(tx, vault, new MethodId(id)))));
    }

    private MethodView add(Tx tx, MethodId id, NewMethod wanted) {
        // Two requests at the same time must not both see the methods of before.
        VaultRow vault = vaults.lockMyRow(tx).orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
        if (vault.state() != VaultState.SETUP) {
            // The check for a replacement does not exist yet, so nobody can have a passed one.
            throw new Refusal(ErrorCode.FRESH_CHECK_REQUIRED);
        }
        if (wanted.cleanLabel().isPresent()) {
            throw new Refusal(ErrorCode.VAULT_LOCKED);
        }
        Optional<MethodId> unfinished = unfinished(tx, vault, wanted);
        unfinished.ifPresent(old -> methods.delete(tx, vault.ref(), old));
        methods.add(tx, vault.ref(), id, wanted.kind());
        return find(tx, vault, id).orElseThrow();
    }

    private Optional<MethodId> unfinished(Tx tx, VaultRow vault, NewMethod wanted) {
        Decision<Optional<MethodId>> decision =
                NewMethodRules.unfinished(
                        wanted.kind(),
                        Optional.ofNullable(wanted.replaces()).map(MethodId::new),
                        methods.all(tx, vault.ref()));
        return switch (decision) {
            case Permitted<Optional<MethodId>>(Optional<MethodId> old) -> old;
            case Refused<Optional<MethodId>>(ErrorCode code) -> throw new Refusal(code);
        };
    }

    private Optional<MethodView> find(Tx tx, VaultRow vault, MethodId id) {
        return methods.all(tx, vault.ref()).stream()
                .filter(method -> method.id().equals(id))
                .findFirst()
                .map(MethodView::of);
    }
}
