package docvault.service.vault;

import java.time.Instant;
import java.util.Optional;

/**
 * One row of vault.unlock_method. Nothing in it is open.
 *
 * @param sealedVaultKey empty only in the state UNTESTED
 * @param lockedContent the label. Empty until the vault is open for the first time
 */
public record StoredMethod(
        MethodId id,
        MethodKind kind,
        MethodState state,
        Optional<SealedVaultKey> sealedVaultKey,
        Optional<byte[]> lockedContent,
        Instant createdAt,
        Optional<Instant> lastUsedAt) {}
