package docvault.pack.chzhtax;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.DocumentTypeDef;
import docvault.pack.api.FieldDef;
import docvault.pack.api.ValueType;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** T-PAC-07: the document types and fields are those of docs/spec/07, sections 5 and 6. */
@Covers({"FR-23", "FR-26"})
class PapersTest {

    private static final ZurichTaxPack PACK = new ZurichTaxPack();

    /** Words of section 6.5 in an ID or a German name. */
    private static final Pattern NEVER =
            Pattern.compile(
                    "ahv_?(?:n|13|versich)|versichertennummer|social_security|religio|konfession"
                            + "|diagnos|treatment|behandlung|illness|krankheit"
                            + "|qr|reference|referenz|login|zugang|tax_code|password",
                    Pattern.CASE_INSENSITIVE);

    /** Numbers that name an account or a contract are there only with their last 4 characters. */
    private static final Set<String> OTHER_IDENTIFIERS =
            Set.of("invoice_number", "receipt_number", "statement_id");

    private static final Comparator<String> BY_TYPE =
            Comparator.comparing(line -> line.substring(0, line.indexOf(' ')));

    @Test
    void theTypesAreThoseOfTheSpecification() throws IOException {
        List<String> written = typesOf(SpecTable.read());

        assertEquals(23, written.size());
        assertEquals(written, typesOfThePack());
    }

    @Test
    void theFieldsAreThoseOfTheSpecification() throws IOException {
        List<String> written = fieldsOf(SpecTable.read());

        assertEquals(written, fieldsOfThePack());
        assertEquals(allIdsOfTheTypes(), Set.copyOf(idsOfTheFields()));
    }

    @Test
    void aChangeInTheSpecificationIsFound() throws IOException {
        String text = SpecTable.read();
        for (String part :
                List.of(
                        "| `donation_receipt` | Spendenbescheinigung |",
                        "| `client_last4`, `tax_value_total` |",
                        "| `net_salary` | 11 Nettolohn | MONEY | yes | yes |",
                        "| `debt_statement` | `creditor` |")) {
            assertTrue(text.contains(part), part);
            String changed = text.replace(part, part.replaceFirst("[a-z]{4,}", "test"));

            assertNotEquals(
                    List.of(typesOfThePack(), fieldsOfThePack()),
                    List.of(typesOf(changed), fieldsOf(changed)),
                    part);
        }
    }

    @Test
    void noForbiddenFieldIsThere() {
        assertEquals(List.of(), PACK.fields().stream().filter(PapersTest::isForbidden).toList());
    }

    /** The planted faults: the search finds each thing of section 6.5. */
    @Test
    void theSearchFindsAForbiddenField() {
        for (String shortId :
                List.of(
                        "ahv_number",
                        "religion",
                        "diagnosis",
                        "treatment_text",
                        "qr_reference",
                        "tax_login_code")) {
            assertTrue(isForbidden(field(shortId, "TEST-Name", ValueType.TEXT)), shortId);
        }
        for (String shortId : List.of("iban", "contract_number", "client_number")) {
            assertTrue(isForbidden(field(shortId, "TEST-Name", ValueType.IDENTIFIER)), shortId);
            assertTrue(isForbidden(field(shortId, "TEST-Name", ValueType.TEXT)), shortId);
        }
        assertTrue(isForbidden(field("test_a", "AHV-Versichertennummer", ValueType.TEXT)));
        assertTrue(isForbidden(field("test_a", "Konfession", ValueType.TEXT)));
        assertFalse(isForbidden(field("iban_last4", "TEST-Name", ValueType.IDENTIFIER)));
    }

    private static boolean isForbidden(FieldDef field) {
        String shortId = shortId(field.id());
        boolean isNumber =
                field.type() == ValueType.IDENTIFIER
                        || shortId.contains("iban")
                        || shortId.contains("number");
        boolean openNumber =
                isNumber
                        && !shortId.endsWith("_last4")
                        && !OTHER_IDENTIFIERS.contains(shortId);
        return openNumber
                || NEVER.matcher(shortId).find()
                || NEVER.matcher(field.originalName()).find();
    }

    private static FieldDef field(String shortId, String originalName, ValueType type) {
        return new FieldDef(
                Names.id(shortId), Names.key("field", shortId), originalName, type, false, false);
    }

    private static List<String> typesOf(String text) {
        return SpecTable.rows(text, "## 5. ", "## 6. ", 6).stream()
                .map(row ->
                        String.join(
                                " | ",
                                SpecTable.code(row.get(0)),
                                row.get(1),
                                SpecTable.codes(row.get(3)).toString()))
                .toList();
    }

    private static List<String> typesOfThePack() {
        return PACK.documentTypes().stream()
                .map(type ->
                        String.join(
                                " | ",
                                named(type.id(), type.nameKey(), "type"),
                                type.originalName(),
                                shortIds(type.duplicateFieldIds()).toString()))
                .toList();
    }

    /** One line for each field of each type, sorted by type and then in the order of the paper. */
    private static List<String> fieldsOf(String text) {
        return SpecTable.rows(text, "### 6.1 ", "### 6.5 ", 7).stream()
                .map(row ->
                        String.join(
                                " | ",
                                SpecTable.code(row.get(0)),
                                SpecTable.code(row.get(1)),
                                row.get(2),
                                row.get(3),
                                row.get(4),
                                row.get(5)))
                .sorted(BY_TYPE)
                .toList();
    }

    private static List<String> fieldsOfThePack() {
        Map<String, FieldDef> fields =
                PACK.fields().stream().collect(Collectors.toMap(FieldDef::id, Function.identity()));
        List<String> lines = new ArrayList<>();
        for (DocumentTypeDef type : PACK.documentTypes()) {
            for (String id : type.fieldIds()) {
                FieldDef field = fields.get(id);
                lines.add(
                        String.join(
                                " | ",
                                shortId(type.id()),
                                named(id, field.nameKey(), "field"),
                                field.originalName(),
                                field.type().name(),
                                field.keyAmount() ? "yes" : "",
                                field.perPerson() ? "yes" : ""));
            }
        }
        return lines.stream().sorted(BY_TYPE).toList();
    }

    private static Set<String> allIdsOfTheTypes() {
        return PACK.documentTypes().stream()
                .flatMap(type -> type.fieldIds().stream())
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static List<String> idsOfTheFields() {
        return PACK.fields().stream().map(FieldDef::id).toList();
    }

    /** The text key belongs to the ID. */
    private static String named(String id, String nameKey, String group) {
        assertEquals("ch-zh-tax." + group + "." + shortId(id), nameKey);
        return shortId(id);
    }

    private static List<String> shortIds(List<String> ids) {
        return ids.stream().map(PapersTest::shortId).toList();
    }

    private static String shortId(String id) {
        assertTrue(id.startsWith("ch-zh-tax."), id);
        return id.substring("ch-zh-tax.".length());
    }
}
