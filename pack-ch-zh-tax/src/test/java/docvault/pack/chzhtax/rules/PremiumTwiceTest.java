package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.PremiumCase.couple;
import static docvault.pack.chzhtax.rules.PremiumCase.single;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.ValueType;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-04 for the rule C16: money that the papers can show twice is a question. */
@Covers({"FR-80", "FR-81"})
class PremiumTwiceTest {

    /** The bills for the health and for the accident premium can both show the reduction. */
    @Test
    void oneReductionOnTwoPapersIsAQuestion() {
        for (String issuer : List.of("TEST-issuer", "TEST-other")) {
            PremiumCase known =
                    single().issuer("TEST-issuer")
                            .paper("health_premiums", reduced("premiums_health"));
            known.issuer(issuer).paper("health_premiums", reduced("premiums_accident"));
            if (issuer.equals("TEST-issuer")) {
                known.assertTwice("2", "premiums.605");
                assertEquals(GuideFieldState.NEEDS_CHECK, known.line("premiums.606").state());
            } else {
                known.assertReady("2", "premiums.605");
            }
        }
    }

    private static Map<String, String> reduced(String field) {
        return Map.of(field, "CHF 3", "premium_reduction", "CHF 1", "reduction_included", "false");
    }

    @Test
    void twoReductionsOnOnePaperAreAQuestion() {
        TestPaper paper =
                new TestPaper("a", "health_premiums", TestYear.PRIMARY)
                        .francs("premiums_health", "3")
                        .francs("premium_reduction", "1")
                        .francs("premium_reduction", "1")
                        .word("reduction_included", ValueType.YES_NO, "false");
        single().paper(paper).assertTwice("2", "premiums.605");
    }

    /** For example a part and the total. */
    @ParameterizedTest
    @CsvSource({
        "health_premiums, premiums_health, premiums.601",
        "health_premiums, premiums_accident, premiums.602",
        "bank_tax_statement, savings_interest, premiums.604"
    })
    void twoAmountsForOnePersonOnOnePaperAreAQuestion(String type, String field, String line) {
        couple().paper(
                        new TestPaper("a", type, TestYear.PRIMARY)
                                .francs(field, "1")
                                .francs(field, "1"))
                .assertTwice("2", line);
        couple().paper(
                        new TestPaper("a", type, TestYear.PRIMARY)
                                .francs(field, "1", TestYear.PRIMARY)
                                .francs(field, "1", TestYear.PARTNER))
                .assertReady("2", line);
        couple().paper(
                        new TestPaper("a", type, TestYear.PRIMARY)
                                .francs(field, "1")
                                .francs(field, "1", TestYear.PARTNER))
                .assertTwice("2", line);
    }
}
