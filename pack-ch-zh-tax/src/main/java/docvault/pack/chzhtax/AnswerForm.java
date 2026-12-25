package docvault.pack.chzhtax;

import java.util.List;
import java.util.stream.Collectors;

/**
 * The answer of a reading: the JSON schema of docs/spec/06, section 6.3, for the fields of one
 * type. It has the portable form, so the limits of docs/spec/07, section 7.2, are not in it.
 */
final class AnswerForm {

    /** Both places are the field IDs of the type. */
    private static final String SCHEMA =
            """
            {
              "type": "object",
              "additionalProperties": false,
              "required": ["documentTypeId", "year", "personHint", "issuer", "documentDate",
                           "values", "notFound"],
              "properties": {
                "documentTypeId": { "type": ["string", "null"] },
                "year": {
                  "type": ["integer", "null"],
                  "description": "the year that the paper is for"
                },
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
                      "fieldId": { "type": "string", "enum": [FIELD_IDS] },
                      "page": { "type": "integer" },
                      "quote": {
                        "type": "string",
                        "description": "exactly as printed, for example CHF 0.01"
                      },
                      "amount": {
                        "type": ["string", "null"],
                        "description": "decimal with a dot, for example 0.01"
                      },
                      "currency": { "type": ["string", "null"], "description": "for example CHF" },
                      "text": {
                        "type": ["string", "null"],
                        "description": "for a field that is not an amount"
                      },
                      "unsure": { "type": "boolean" }
                    }
                  }
                },
                "notFound": {
                  "type": "array",
                  "items": { "type": "string", "enum": [FIELD_IDS] },
                  "description": "field IDs that are not on the paper"
                }
              }
            }
            """;

    private AnswerForm() {}

    static String of(List<String> fieldIds) {
        String ids =
                fieldIds.stream().map(id -> "\"" + id + "\"").collect(Collectors.joining(", "));
        return SCHEMA.replace("FIELD_IDS", ids);
    }
}
