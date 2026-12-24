package docvault.pack.api;

import java.util.Objects;

/** A value that a paper can hold. */
public record FieldDef(
        String id,
        String nameKey,
        String originalName,
        ValueType type,
        boolean keyAmount,
        boolean perPerson) {

    public FieldDef {
        Rules.text(id, "id");
        Rules.text(nameKey, "nameKey");
        Rules.text(originalName, "originalName");
        Objects.requireNonNull(type, "type");
    }
}
