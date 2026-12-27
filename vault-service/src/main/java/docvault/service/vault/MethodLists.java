package docvault.service.vault;

import docvault.crypto.MethodList;
import docvault.service.db.Tx;
import docvault.service.session.MethodSealer;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The check value of the stored list of unlock methods (docs/spec/01, section 6.2). Between two
 * reads of the table, somebody else can change it. So the new value never comes from a second read.
 */
@Singleton
class MethodLists {

    /**
     * The list as this service knows it. Only a check makes one, and each change gives a new one.
     * The table can differ from it. Then the next use of the list finds the difference.
     */
    static final class OurList {

        private final VaultRow vault;
        private final List<StoredMethod> methods;

        private OurList(VaultRow vault, List<StoredMethod> methods) {
            this.vault = vault;
            this.methods = List.copyOf(methods);
        }

        VaultRow vault() {
            return vault;
        }

        /** UNTESTED to ENROLLED. */
        OurList enrolled(MethodId id, SealedVaultKey key) {
            return with(id, MethodState.ENROLLED, Optional.of(key));
        }

        /** ENROLLED to ACTIVE. The keys stay as they were at the check. */
        OurList activated(MethodId id) {
            return with(id, MethodState.ACTIVE, Optional.empty());
        }

        /** This one is ACTIVE, and the ACTIVE one of its kind is gone. */
        OurList replacedBy(MethodId id) {
            Optional<MethodKind> kind =
                    methods.stream()
                            .filter(one -> one.id().equals(id))
                            .map(StoredMethod::kind)
                            .findFirst();
            return new OurList(
                            vault,
                            methods.stream()
                                    .filter(one ->
                                            one.id().equals(id)
                                                    || !kind.equals(Optional.of(one.kind())))
                                    .toList())
                    .activated(id);
        }

        List<StoredMethod> methods() {
            return methods;
        }

        /** After the removal of all others. */
        OurList onlyActive() {
            return new OurList(
                    vault,
                    methods.stream().filter(one -> one.state() == MethodState.ACTIVE).toList());
        }

        /** After a key change. It needs a new sealed key for each method. */
        OurList sealedAgain(VaultRow next, Map<MethodId, SealedVaultKey> keys) {
            return new OurList(
                    next,
                    methods.stream()
                            .map(one -> changed(one, one.state(), Optional.of(keys.get(one.id()))))
                            .toList());
        }

        boolean hasActive(MethodKind kind) {
            return methods.stream()
                    .anyMatch(one -> one.kind() == kind && one.state() == MethodState.ACTIVE);
        }

        private OurList with(MethodId id, MethodState state, Optional<SealedVaultKey> newKey) {
            return new OurList(
                    vault,
                    methods.stream()
                            .map(one -> one.id().equals(id) ? changed(one, state, newKey) : one)
                            .toList());
        }

        private static StoredMethod changed(
                StoredMethod old, MethodState state, Optional<SealedVaultKey> newKey) {
            return new StoredMethod(
                    old.id(),
                    old.kind(),
                    state,
                    newKey.or(old::sealedVaultKey),
                    old.lockedContent(),
                    old.createdAt(),
                    old.lastUsedAt());
        }

        private MethodList forTheCheck() {
            return VaultKeyTests.listOf(vault, methods);
        }
    }

    private final VaultDao vaults;

    @Inject
    MethodLists(VaultDao vaults) {
        this.vaults = vaults;
    }

    /**
     * Empty when somebody else changed the list. Then no new value may be written.
     *
     * @param read all methods of the vault, from one read
     */
    Optional<OurList> check(Tx tx, VaultRow vault, List<StoredMethod> read, MethodSealer key) {
        OurList list = new OurList(vault, read);
        return vaults.proof(tx, vault.ref())
                .methodListCheck()
                .filter(check -> key.isMethodListCheck(list.forTheCheck(), check))
                .map(check -> list);
    }

    /** Before the first vault key, no method can have a key. One that has it is not ours. */
    OurList withoutKeys(VaultRow vault, List<StoredMethod> read) {
        return new OurList(
                vault, read.stream().filter(one -> one.state() == MethodState.UNTESTED).toList());
    }

    /** The last step of each change of the list. */
    void save(Tx tx, OurList list, MethodSealer key) {
        byte[] check = key.methodListCheck(list.forTheCheck());
        if (!vaults.saveMethodListCheck(tx, list.vault().ref(), check)) {
            throw new Refusal(ErrorCode.KEY_CHANGE_RUNNING);
        }
    }
}
