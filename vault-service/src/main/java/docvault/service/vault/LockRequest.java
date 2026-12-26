package docvault.service.vault;

import docvault.service.web.FieldCode;
import docvault.service.web.Refusal;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** The body of POST /api/vault/lock (docs/spec/03, section 9). */
@Schema(requiredProperties = "scope")
public record LockRequest(LockScope scope) {

    void check() {
        if (scope == null) {
            throw Refusal.ofField("scope", FieldCode.REQUIRED);
        }
    }
}
