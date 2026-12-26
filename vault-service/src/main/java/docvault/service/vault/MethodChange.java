package docvault.service.vault;

import docvault.service.web.FieldCode;
import docvault.service.web.Refusal;
import docvault.service.web.Texts;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** The body of PATCH /api/vault/methods/{methodId} (docs/spec/03, section 9.1). */
// holds content
@Schema(requiredProperties = "label")
public record MethodChange(String label) {

    /** A method without a name would look like one that nobody has named yet. */
    String cleanLabel() {
        return Texts.line("label", label)
                .orElseThrow(() -> Refusal.ofField("label", FieldCode.REQUIRED));
    }

    @Override
    public String toString() {
        return "MethodChange";
    }
}
