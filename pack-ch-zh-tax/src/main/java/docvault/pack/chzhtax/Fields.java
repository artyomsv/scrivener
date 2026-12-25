package docvault.pack.chzhtax;

import docvault.pack.api.FieldDef;
import docvault.pack.api.ValueType;
import java.util.List;
import java.util.stream.Stream;

/**
 * All fields of docs/spec/07, section 6, each once, also if several types hold it. A number or name
 * of section 6.5 is never one of them, for example the AHV number.
 */
final class Fields {

    static final List<FieldDef> ALL =
            Stream.of(SalaryFields.ALL, CostFields.ALL, AssetFields.ALL, OfficeFields.ALL)
                    .flatMap(List::stream)
                    .toList();

    private Fields() {}

    static FieldDef amount(String shortId, String originalName) {
        return field(shortId, originalName, ValueType.MONEY, false, false);
    }

    /** An amount that goes to the return. */
    static FieldDef keyAmount(String shortId, String originalName) {
        return field(shortId, originalName, ValueType.MONEY, true, false);
    }

    /** An amount that can count for one person or one child. */
    static FieldDef personAmount(String shortId, String originalName) {
        return field(shortId, originalName, ValueType.MONEY, false, true);
    }

    static FieldDef personKeyAmount(String shortId, String originalName) {
        return field(shortId, originalName, ValueType.MONEY, true, true);
    }

    static FieldDef other(String shortId, String originalName, ValueType type) {
        return field(shortId, originalName, type, false, false);
    }

    private static FieldDef field(
            String shortId, String originalName, ValueType type, boolean key, boolean perPerson) {
        return new FieldDef(
                Names.id(shortId), Names.key("field", shortId), originalName, type, key, perPerson);
    }
}
