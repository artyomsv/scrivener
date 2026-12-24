package docvault.service.pack;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-OPS-01: start check 13 wants the portable form of docs/spec/06, section 8.1. Each fault is
 * planted into a good schema.
 */
@Covers("FR-86")
class AnswerSchemaTest {

    @Test
    void theSchemaOfTheSpecificationIsPortable() {
        assertTrue(AnswerSchema.isPortable(ReadingPack.SCHEMA));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{'type': 'string'}",
                "{'type': ['string', 'null'], 'description': 'TEST'}",
                "{'type': 'string', 'enum': ['TEST-a', 'TEST-b']}",
                "{'type': ['string', 'null'], 'enum': ['TEST-a', null]}",
                "{'type': 'integer'}",
                "{'type': ['number', 'null']}",
                "{'type': 'boolean'}",
                "{'type': 'array', 'items': {'type': 'string'}}",
                "{'type': ['object', 'null'], 'additionalProperties': false, 'required': ['b'],"
                        + " 'properties': {'b': {'type': 'string'}}}"
            })
    void aPortablePropertyIsNoFault(String property) {
        assertTrue(AnswerSchema.isPortable(withProperty(property)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                // Limits are checked by code
                "{'type': 'string', 'pattern': '^TEST$'}",
                "{'type': 'string', 'maxLength': 200}",
                "{'type': 'string', 'minLength': 1}",
                "{'type': 'integer', 'minimum': 1}",
                "{'type': 'array', 'items': {'type': 'string'}, 'maxItems': 200}",
                "{'type': 'string', 'format': 'date'}",
                // Other words and types
                "{'oneOf': [{'type': 'string'}, {'type': 'null'}]}",
                "{'$ref': '#/properties/a'}",
                "{}",
                "'string'",
                "true",
                "{'type': 'null'}",
                "{'type': 'TEST'}",
                "{'type': 1}",
                "{'type': []}",
                "{'type': ['string']}",
                "{'type': ['string', 'integer']}",
                "{'type': ['null', 'string']}",
                "{'type': [1, 'null']}",
                "{'type': ['string', 'integer', 'null']}",
                "{'type': 'string', 'description': 1}",
                "{'type': 'string', 'items': {'type': 'string'}}",
                "{'type': 'array'}",
                "{'type': 'array', 'items': [{'type': 'string'}]}",
                "{'type': 'array', 'items': {'type': 'string', 'maxLength': 1}}",
                "{'type': 'string', 'enum': []}",
                "{'type': 'string', 'enum': 'TEST-a'}",
                "{'type': 'string', 'enum': ['TEST-a', null]}",
                "{'type': ['string', 'null'], 'enum': ['TEST-a']}",
                "{'type': 'string', 'enum': ['TEST-a', 'TEST-a']}",
                "{'type': 'integer', 'enum': [1]}",
                // Objects that are open, empty or have an optional field
                "{'type': 'object', 'required': ['b'], 'properties': {'b': {'type': 'string'}}}",
                "{'type': 'object', 'additionalProperties': true, 'required': ['b'],"
                        + " 'properties': {'b': {'type': 'string'}}}",
                "{'type': 'object', 'additionalProperties': false, 'required': [],"
                        + " 'properties': {}}",
                "{'type': 'object', 'additionalProperties': false,"
                        + " 'properties': {'b': {'type': 'string'}}}",
                "{'type': 'object', 'additionalProperties': false, 'required': ['b'],"
                        + " 'properties': {'b': {'type': 'string'}, 'c': {'type': 'string'}}}",
                "{'type': 'object', 'additionalProperties': false, 'required': ['b', 'b'],"
                        + " 'properties': {'b': {'type': 'string'}, 'c': {'type': 'string'}}}",
                "{'type': 'object', 'additionalProperties': false, 'required': ['b', 'c'],"
                        + " 'properties': {'b': {'type': 'string'}}}"
            })
    void anotherShapeIsAFault(String property) {
        assertFalse(AnswerSchema.isPortable(withProperty(property)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "TEST",
                "null",
                "[]",
                "{'type': 'string'}",
                "{'type': ['object', 'null'], 'additionalProperties': false, 'required': ['a'],"
                        + " 'properties': {'a': {'type': 'string'}}}",
                "{'type': 'object', 'type': 'object', 'additionalProperties': false,"
                        + " 'required': ['a'], 'properties': {'a': {'type': 'string'}}}",
                "{'type': 'object', 'additionalProperties': false, 'required': ['a'],"
                        + " 'properties': {'a': {'type': 'string'}}} {}"
            })
    void theAnswerIsOneObject(String schema) {
        assertFalse(AnswerSchema.isPortable(json(schema)));
    }

    private static String withProperty(String property) {
        return json(
                "{'type': 'object', 'additionalProperties': false, 'required': ['a'],"
                        + " 'properties': {'a': "
                        + property
                        + "}}");
    }

    private static String json(String text) {
        return text.replace('\'', '"');
    }
}
