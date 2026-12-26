package docvault.service.vault;

import java.time.Instant;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * An unlock check as its user sees it (docs/spec/03, section 9.1).
 *
 * @param vaultId the browser needs it to make the unlock key
 * @param methodId the method whose unlock key must come
 */
@Schema(requiredProperties = {"id", "vaultId", "purpose", "state", "expiresAt", "methodId"})
public record CheckView(
        UUID id,
        UUID vaultId,
        CheckPurpose purpose,
        CheckState state,
        Instant expiresAt,
        UUID methodId) {

    static CheckView of(CheckId id, VaultId vault, UnlockCheck check) {
        return new CheckView(
                id.value(),
                vault.value(),
                check.purpose(),
                check.state(),
                check.expiresAt(),
                check.method().value());
    }
}
