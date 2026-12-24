package docvault.pack.api;

import java.util.List;

/** A kind of paper. The fields in the second list find a paper that is there twice. */
public record DocumentTypeDef(
        String id,
        String nameKey,
        String originalName,
        List<String> fieldIds,
        List<String> duplicateFieldIds) {

    public DocumentTypeDef {
        Rules.text(id, "id");
        Rules.text(nameKey, "nameKey");
        Rules.text(originalName, "originalName");
        fieldIds = Rules.texts(fieldIds, "fieldIds");
        duplicateFieldIds = Rules.texts(duplicateFieldIds, "duplicateFieldIds");
    }
}
