package docvault.pack.chzhtax;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-10: each row of docs/spec/07, section 7.3, has its rule in the reading of its type. */
@Covers("FR-23")
class ReadingRulesTest {

    private static final ZurichTaxPack PACK = new ZurichTaxPack();

    @Test
    void eachTypeOfTheTableHasOwnRules() throws IOException {
        List<List<String>> rows = SpecTable.rows(SpecTable.read(), "### 7.3 ", "## 8. ", 3);

        assertEquals(11, rows.size());
        for (List<String> row : rows) {
            String type = Names.id(SpecTable.code(row.get(0)));
            assertFalse(ReadingRules.of(type).isEmpty(), type);
        }
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "salary_certificate | by the printed number or letter of its line",
                "salary_certificate | only if the box has a cross",
                "bank_tax_statement | Read only the totals of the summary page.",
                "bank_interest_statement | one set of values for each account",
                "pillar3a_certificate | are two fields. Never add them.",
                "pension_fund_purchase | is field j",
                "health_premiums | Return the sum of the year, not of a month.",
                "medical_bill | Never read the kind of illness or treatment.",
                "childcare_statement | If the paper shows an amount for meals",
                "tax_decision | are two papers or two parts.",
                "filed_return | is in the column Staatssteuer",
                "unsupported_tax_paper | Return no amount and no other fact."
            })
    void theRuleOfTheTypeIsInItsReading(String shortId, String rule) {
        String text = PACK.extraction(Names.id(shortId)).orElseThrow().instructions();

        assertTrue(text.contains(rule), rule);
    }
}
