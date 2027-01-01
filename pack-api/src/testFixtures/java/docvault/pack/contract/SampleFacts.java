package docvault.pack.contract;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.DocumentTypeDef;
import docvault.pack.api.FieldDef;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.Pack;
import docvault.pack.api.PersonFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Made-up papers for any pack: one of each document type, with a checked value in each field. */
final class SampleFacts {

    private static final UUID PERSON = id("TEST-person");

    private SampleFacts() {}

    static YearFacts of(Pack pack, int year) {
        return new YearFacts(
                year,
                List.of(new PersonFact(PERSON, "PRIMARY", Optional.of(1970))),
                pack.documentTypes().stream().map(type -> document(pack, type, year)).toList());
    }

    static List<OwnEntry> entries(Pack pack, int year) {
        return pack.ownEntries(year).stream()
                .map(entry ->
                        new OwnEntry(
                                entry.id(),
                                entry.money() ? Optional.of(money(pack)) : Optional.empty(),
                                entry.money() ? Optional.empty() : Optional.of("TEST-text"),
                                Optional.empty()))
                .toList();
    }

    private static DocumentFact document(Pack pack, DocumentTypeDef type, int year) {
        String name = year + " " + type.id();
        List<ValueFact> values =
                pack.fields().stream()
                        .filter(field -> type.fieldIds().contains(field.id()))
                        .map(field -> value(pack, field, id(name + " " + field.id())))
                        .toList();
        return new DocumentFact(
                id(name), type.id(), Optional.of(PERSON), Optional.of("TEST-issuer"), true, values);
    }

    private static ValueFact value(Pack pack, FieldDef field, UUID valueId) {
        boolean isMoney = field.type() == ValueType.MONEY;
        return new ValueFact(
                valueId,
                field.id(),
                field.type(),
                text(field.type()),
                isMoney ? Optional.of(money(pack)) : Optional.empty(),
                ValueState.CHECKED,
                Optional.empty(),
                Optional.empty());
    }

    private static Money money(Pack pack) {
        return new Money(new BigDecimal("0.01"), pack.info().currency());
    }

    /** The forms of docs/spec/05, section 9.2. */
    private static String text(ValueType type) {
        return switch (type) {
            case MONEY -> "0.01";
            case NUMBER, PERCENT -> "1";
            case DATE -> "1970-01-01";
            case YEAR -> "1970";
            case TEXT -> "TEST-text";
            case IDENTIFIER -> "TEST-ID";
            case YES_NO -> "true";
        };
    }

    private static UUID id(String name) {
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }
}
