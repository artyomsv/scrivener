package docvault.service.pack;

import docvault.pack.api.AgentDef;
import docvault.pack.api.DocumentTypeDef;
import docvault.pack.api.ExtractionDef;
import docvault.pack.api.FieldDef;
import docvault.pack.api.OwnEntryDef;
import docvault.pack.api.SourceNeed;
import docvault.pack.api.SplitDef;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearSupport;
import java.util.List;
import java.util.Optional;

/**
 * The pack of all tests that read values: one type, one field with money, one field that finds a
 * duplicate, and one source. No product and no image holds it.
 */
public final class ReadingPack extends SmallPack {

    public static final String ID = "TEST-read";
    public static final String LETTER = ID + ".letter";
    public static final String AMOUNT = ID + ".amount";
    public static final String NUMBER = ID + ".number";

    /** The only year with a return. */
    public static final int RETURN_YEAR = 1970;

    /** An own entry of money. */
    public static final String OWN_AMOUNT = ID + ".own.amount";

    /** An own entry with a text. */
    public static final String OWN_TEXT = ID + ".own.text";

    public static final String SOURCE = ID + ".src.guide";

    /** The answer of docs/spec/06, section 6.3, with the two fields as a list. */
    static final String SCHEMA =
            """
            {
              "type": "object",
              "additionalProperties": false,
              "required": ["documentTypeId", "year", "personHint", "issuer", "documentDate",
                           "values", "notFound"],
              "properties": {
                "documentTypeId": { "type": ["string", "null"] },
                "year": { "type": ["integer", "null"], "description": "the year of the paper" },
                "personHint": { "type": ["string", "null"], "description": "name as printed" },
                "issuer": { "type": ["string", "null"], "description": "as printed" },
                "documentDate": { "type": ["string", "null"], "description": "as printed" },
                "values": {
                  "type": "array",
                  "items": {
                    "type": "object",
                    "additionalProperties": false,
                    "required": ["fieldId", "page", "quote", "amount", "currency", "text",
                                 "unsure"],
                    "properties": {
                      "fieldId": { "type": "string", "enum": ["%s", "%s"] },
                      "page": { "type": "integer" },
                      "quote": { "type": "string", "description": "exactly as printed" },
                      "amount": { "type": ["string", "null"], "description": "like 0.01" },
                      "currency": { "type": ["string", "null"], "description": "like CHF" },
                      "text": { "type": ["string", "null"], "description": "if no amount" },
                      "unsure": { "type": "boolean" }
                    }
                  }
                },
                "notFound": { "type": "array", "items": { "type": "string" } }
              }
            }
            """
                    .formatted(AMOUNT, NUMBER);

    public ReadingPack() {
        super(
                ID,
                List.of(
                        new DocumentTypeDef(
                                LETTER,
                                ID + ".type.letter",
                                "TEST-Brief",
                                List.of(AMOUNT, NUMBER),
                                List.of(NUMBER))),
                List.of(
                        new FieldDef(
                                AMOUNT,
                                ID + ".field.amount",
                                "TEST-Betrag",
                                ValueType.MONEY,
                                true,
                                false),
                        new FieldDef(
                                NUMBER,
                                ID + ".field.number",
                                "TEST-Nummer",
                                ValueType.IDENTIFIER,
                                false,
                                false)));
    }

    @Override
    public YearSupport yearSupport(int year) {
        if (year < RETURN_YEAR) {
            return YearSupport.NOT_SUPPORTED;
        }
        return year == RETURN_YEAR ? YearSupport.FULL : YearSupport.ARCHIVE_ONLY;
    }

    @Override
    public List<OwnEntryDef> ownEntries(int year) {
        return year == RETURN_YEAR
                ? List.of(
                        new OwnEntryDef(OWN_AMOUNT, OWN_AMOUNT, true),
                        new OwnEntryDef(OWN_TEXT, OWN_TEXT, false))
                : List.of();
    }

    @Override
    public Optional<String> germanText(String key) {
        return List.of(ID + ".guide", OWN_AMOUNT, OWN_TEXT).contains(key)
                ? Optional.of("TEST-Angabe")
                : super.germanText(key);
    }

    @Override
    public SplitDef split() {
        return new SplitDef("TEST-split-1", "A new paper starts with the words TEST-Brief.");
    }

    @Override
    public Optional<ExtractionDef> extraction(String documentTypeId) {
        return documentTypeId.equals(LETTER)
                ? Optional.of(
                        new ExtractionDef(
                                "TEST-read-1",
                                "Return only the amount and the number, exactly as printed.",
                                SCHEMA,
                                false))
                : Optional.empty();
    }

    @Override
    public AgentDef agent(int year) {
        return new AgentDef(
                "TEST-agent-1", "Answer only from the TEST- papers.", List.of("TEST-place"));
    }

    @Override
    public List<SourceNeed> sources(int year) {
        return List.of(
                new SourceNeed(
                        SOURCE, "TEST-Office", SOURCE, "TEST-place", 1970, Optional.empty()));
    }
}
