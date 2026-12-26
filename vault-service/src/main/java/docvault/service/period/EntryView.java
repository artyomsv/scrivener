package docvault.service.period;

import com.fasterxml.jackson.annotation.JsonInclude;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.OwnEntryDef;
import docvault.service.web.FieldCode;
import docvault.service.web.Refusal;
import docvault.service.web.Texts;
import java.util.Optional;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * An own entry in a request and in an answer (docs/spec/03, section 14).
 *
 * @param amount only for an entry of money
 * @param text for all others
 */
// holds content
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "OwnEntry", requiredProperties = "fieldId")
public record EntryView(String fieldId, AmountView amount, String text, String note) {

    static EntryView of(OwnEntry entry) {
        return new EntryView(
                entry.fieldId(),
                entry.amount().map(AmountView::of).orElse(null),
                entry.text().orElse(null),
                entry.note().orElse(null));
    }

    /**
     * The checked entry.
     *
     * @param def what the pack says about this entry
     */
    OwnEntry read(OwnEntryDef def, String packCurrency) {
        Optional<String> cleanNote = Texts.note("note", note);
        if (def.money()) {
            if (text != null) {
                throw Refusal.ofField("text", FieldCode.NOT_ALLOWED);
            }
            if (amount == null) {
                throw Refusal.ofField("amount", FieldCode.REQUIRED);
            }
            return new OwnEntry(
                    fieldId, Optional.of(amount.read(packCurrency)), Optional.empty(), cleanNote);
        }
        if (amount != null) {
            throw Refusal.ofField("amount", FieldCode.NOT_ALLOWED);
        }
        String cleanText =
                Texts.line("text", text)
                        .orElseThrow(() -> Refusal.ofField("text", FieldCode.REQUIRED));
        return new OwnEntry(fieldId, Optional.empty(), Optional.of(cleanText), cleanNote);
    }

    @Override
    public String toString() {
        return "EntryView[]";
    }
}
