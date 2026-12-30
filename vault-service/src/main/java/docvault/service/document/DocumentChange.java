package docvault.service.document;

import docvault.service.web.FieldCode;
import docvault.service.web.Refusal;
import docvault.service.web.Texts;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The body of PATCH /api/documents/{documentId} (docs/spec/03, section 10). Its first form changes
 * only the name. Type, year, person and issuer come with their marks.
 *
 * @param version the one that the person saw
 */
// holds content
@Schema(requiredProperties = {"version", "name"})
public record DocumentChange(Integer version, String name) {

    /** The name to store. Refuses what is wrong without a look at the document. */
    String checkedName() {
        if (version == null) {
            throw Refusal.ofField("version", FieldCode.REQUIRED);
        }
        return Texts.line("name", name)
                .orElseThrow(() -> Refusal.ofField("name", FieldCode.REQUIRED));
    }

    @Override
    public String toString() {
        return "DocumentChange";
    }
}
