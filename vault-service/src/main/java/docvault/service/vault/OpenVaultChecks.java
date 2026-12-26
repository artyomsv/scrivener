package docvault.service.vault;

import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.session.OpenVaults;
import docvault.service.vault.Decision.Permitted;
import docvault.service.vault.Decision.Refused;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/** The work of a check that needs the open vault of this browser. It is one transaction. */
@Singleton
class OpenVaultChecks {

    /** What to do when the key may come. It can run twice. */
    @FunctionalInterface
    interface CheckWork {

        /** A refused decision is stored. A thrown refusal changes nothing. */
        Decision<CheckView> in(Tx tx, VaultRow vault, UnlockCheck check, OpenVault open);
    }

    private final Sql sql;
    private final UnlockChecks rules;
    private final VaultDao vaults;
    private final OpenVaults openVaults;

    @Inject
    OpenVaultChecks(Sql sql, UnlockChecks rules, VaultDao vaults, OpenVaults openVaults) {
        this.sql = sql;
        this.rules = rules;
        this.vaults = vaults;
        this.openVaults = openVaults;
    }

    CheckView run(KeyRequest request, CheckWork work) {
        if (request.session().isEmpty()) {
            // The rules know the right refusal, for example for a check of another person.
            CheckEnds.resultOf(sql.asUser(tx -> accept(tx, request)));
            throw new Refusal(ErrorCode.VAULT_LOCKED);
        }
        VaultId id =
                sql.asUser(vaults::mine).orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND)).id();
        Decision<CheckView> decision =
                openVaults.withVault(
                        id,
                        request.session().get(),
                        (tx, ref, open) ->
                                switch (accept(tx, request)) {
                                    case Refused<UnlockCheck>(ErrorCode code) ->
                                            new Refused<>(code);
                                    case Permitted<UnlockCheck>(UnlockCheck check) ->
                                            work.in(
                                                    tx,
                                                    vaults.myRow(tx).orElseThrow(),
                                                    check,
                                                    open);
                                });
        return CheckEnds.resultOf(decision);
    }

    private Decision<UnlockCheck> accept(Tx tx, KeyRequest request) {
        return rules.accept(tx, request.owner(), request.isOpen(), request.check(), request.head());
    }
}
