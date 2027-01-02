package docvault.service.accesslog;

import java.util.Optional;
import java.util.UUID;

/**
 * One access, as the log keeps it. It has no field for a text.
 *
 * @param reason only for VAULT_LOCKED, and always there
 * @param recordId the public ID of a record of any type, but never the one of the vault
 * @param sessionId the public ID of the vault session
 */
public record AccessEvent(
        AccessAction action,
        Optional<LockReason> reason,
        Optional<UUID> recordId,
        Optional<UUID> sessionId) {

    public AccessEvent {
        if (reason.isPresent() != (action == AccessAction.VAULT_LOCKED)) {
            throw new IllegalArgumentException("a lock and its reason belong together");
        }
    }

    /** An action on a record, without a vault session. */
    public static AccessEvent of(AccessAction action, UUID recordId) {
        return new AccessEvent(action, Optional.empty(), Optional.of(recordId), Optional.empty());
    }
}
