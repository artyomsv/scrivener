package docvault.service.vault;

import docvault.service.web.FieldCode;
import docvault.service.web.Refusal;
import docvault.service.web.Texts;
import java.util.Optional;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The body of POST /api/vault/methods (docs/spec/03, section 9.1). It has no field for a code or a
 * key: they never leave the browser.
 *
 * @param label only while the vault is open, because the vault key must lock it
 * @param replaces the method of the same kind that the new one follows
 */
// holds content
@Schema(requiredProperties = "kind")
public record NewMethod(MethodKind kind, String label, UUID replaces) {

    void check() {
        if (kind == null) {
            throw Refusal.ofField("kind", FieldCode.REQUIRED);
        }
        cleanLabel();
    }

    Optional<String> cleanLabel() {
        return Texts.line("label", label);
    }

    /** A recovery key has at least its number. */
    boolean hasContent() {
        return kind == MethodKind.RECOVERY_KEY || cleanLabel().isPresent();
    }

    @Override
    public String toString() {
        return "NewMethod";
    }
}
