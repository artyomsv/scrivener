package docvault.service.vault;

import docvault.service.vault.Decision.Permitted;
import docvault.service.vault.Decision.Refused;
import docvault.service.web.ErrorCode;
import java.util.List;
import java.util.Optional;

/** Says if a new method may come into a vault in SETUP (docs/spec/03, section 9.1). */
final class NewMethodRules {

    private NewMethodRules() {}

    /**
     * What goes away before the new method comes: the unfinished one of this kind. An active one
     * stays until the new one has passed its test.
     *
     * @param all the methods of the own vault. So the ID of another user is the same as none
     */
    static Decision<Optional<MethodId>> unfinished(
            MethodKind kind, Optional<MethodId> replaces, List<StoredMethod> all) {
        List<StoredMethod> ofKind = all.stream().filter(one -> one.kind() == kind).toList();
        Optional<ErrorCode> fault =
                replaces.map(id -> faultOf(id, kind, all))
                        .orElseGet(() ->
                                ofKind.isEmpty()
                                        ? Optional.empty()
                                        : Optional.of(ErrorCode.STATE_CONFLICT));
        if (fault.isPresent()) {
            return new Refused<>(fault.get());
        }
        Optional<StoredMethod> old =
                ofKind.stream().filter(one -> one.state() != MethodState.ACTIVE).findFirst();
        // Its paper can exist, so only a new vault key ends it. That needs the open vault.
        return old.filter(one -> one.state() == MethodState.ENROLLED).isPresent()
                ? new Refused<>(ErrorCode.VAULT_LOCKED)
                : new Permitted<>(old.map(StoredMethod::id));
    }

    private static Optional<ErrorCode> faultOf(
            MethodId replaces, MethodKind kind, List<StoredMethod> all) {
        Optional<StoredMethod> named =
                all.stream().filter(one -> one.id().equals(replaces)).findFirst();
        if (named.isEmpty()) {
            return Optional.of(ErrorCode.NOT_FOUND);
        }
        // Without its code nothing opens the vault, so an unfinished code starts the set-up again.
        boolean isRight =
                named.get().kind() == kind
                        && (named.get().state() == MethodState.ACTIVE
                                || kind == MethodKind.RECOVERY_KEY);
        return isRight ? Optional.empty() : Optional.of(ErrorCode.STATE_CONFLICT);
    }
}
