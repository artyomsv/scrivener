package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.PremiumCase.constant;
import static docvault.pack.chzhtax.rules.PremiumCase.couple;
import static docvault.pack.chzhtax.rules.PremiumCase.single;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideFieldState;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-PAC-04 for the rules C16 and C17: what the papers and the own entries do not say clearly is a
 * question. It never makes the deduction higher or lower without a sign.
 */
@Covers({"FR-80", "FR-81"})
class PremiumDoubtsTest {

    private static final List<String> COLUMNS = List.of(".state", ".federal");

    private static final String[] TOTALS = {
        "premiums.607", "premiums.606", "premiums.270.state", "deductions.270.federal"
    };

    private static final UUID UNKNOWN = TestYear.id("TEST-unknown");

    private static final Map<String, String> HEALTH = Map.of("premiums_health", "CHF 1");
    private static final Map<String, String> ACCIDENT =
            Map.of("amount", "CHF 1", "premium_kind", "ACCIDENT");
    private static final Map<String, String> LIFE =
            Map.of("amount", "CHF 1", "premium_kind", "LIFE");

    private static Map<String, String> bill(String kind, String number) {
        return Map.of("amount", "CHF 1", "premium_kind", kind, "invoice_number", number);
    }

    private static void assertOpen(PremiumCase known, String note, String line) {
        known.assertOpen(note, line);
        known.assertOpen(note, TOTALS);
    }

    /** Guide 2026, page 14: a payment into pillar 3a ends the right to the higher limit. */
    @ParameterizedTest
    @ValueSource(strings = {"line_260", "line_261", "line_264"})
    void anOwnDeductionForPillar3aGivesTheLowerLimit(String entry) {
        PremiumCase known =
                couple().health("1")
                        .says("pension_fund_p1", "NO")
                        .says("pension_fund_p2", "NO")
                        .own(entry, "0.01");
        for (String column : COLUMNS) {
            known.assertReady(constant("premium_couple" + column), "premiums.611" + column);
            known.assertReady(constant("premium_couple" + column), "premiums.616" + column);
        }

        known.own(entry, "0.00");
        known.assertReady(constant("premium_couple_no_pension.state"), "premiums.611.state");
        known.own(entry, "-0.01").assertOpen(PremiumTexts.FUND_CONTRADICTS, "premiums.611.state");
        known.without(entry)
                .says(entry, "TEST-text")
                .assertOpen(PremiumTexts.FUND_CONTRADICTS, "premiums.611.state");
    }

    @ParameterizedTest
    @ValueSource(strings = {"pillar3a_certificate", "pension_fund_purchase"})
    void aCertificateWithoutItsAmountGivesNoHigherLimit(String type) {
        PremiumCase known =
                single().health("1").says("pension_fund_p1", "NO").paper(type, Map.of());
        for (String column : COLUMNS) {
            known.assertOpen(
                    PremiumTexts.FUND_CONTRADICTS,
                    "premiums.612" + column,
                    "premiums.616" + column,
                    "deductions.270" + column);
        }
    }

    @ParameterizedTest
    @CsvSource({
        "bank_interest_statement, interest_gross, CHF 0.01, , ",
        "bank_interest_statement, tax_value, CHF 0.01, , ",
        "bank_tax_statement, income_a, CHF 0.01, income_b, CHF 0.00",
        "bank_tax_statement, income_a, CHF 0.00, income_b, CHF 0.01",
        "bank_tax_statement, income_a, CHF 0.00, , "
    })
    void anInterestThatThePackCannotNameIsAQuestion(
            String type, String field, String amount, String other, String otherAmount) {
        Map<String, String> values = new HashMap<>(Map.of(field, amount));
        if (other != null) {
            values.put(other, otherAmount);
        }
        assertOpen(single().health("1").paper(type, values), PremiumTexts.INTEREST, "premiums.604");
        assertOpen(
                single().paper("bank_tax_statement", Map.of("savings_interest", "CHF 1"))
                        .paper(type, values),
                PremiumTexts.INTEREST,
                "premiums.604");
        single().health("1")
                .paper(type, values)
                .own("line_604", "1")
                .assertAmount("2", "premiums.607");
    }

    @Test
    void aBankPaperWithoutIncomeSaysNothing() {
        PremiumCase known =
                single().health("1")
                        .paper("bank_interest_statement", Map.of("interest_gross", "CHF 0.00"))
                        .paper(
                                "bank_tax_statement",
                                Map.of("income_a", "CHF 0.00", "income_b", "CHF 0.00"));
        known.assertEmpty("premiums.604");
        known.assertReady("1", "premiums.606");

        // A 0 that nobody checked can be a wrong reading.
        for (String field : List.of("interest_gross", "income_a", "income_b")) {
            assertEquals(
                    GuideFieldState.NEEDS_CHECK,
                    known.lineWithout("premiums.604", known.value(field)).state(),
                    field);
        }
    }

    /** The user typed the income of a bank paper that is not in the vault. */
    @ParameterizedTest
    @ValueSource(strings = {"line_150", "line_539", "line_542"})
    void anOwnIncomeCanHoldAnInterestToo(String entry) {
        PremiumCase known = single().health("1").own(entry, "0.01");
        assertOpen(known, PremiumTexts.INTEREST, "premiums.604");

        known.own(entry, "0.00").assertEmpty("premiums.604");
        known.assertReady("1", "premiums.606");
        single().own(entry, "0.01")
                .paper("bank_tax_statement", Map.of("savings_interest", "CHF 1"))
                .assertReady("1", "premiums.604");
    }

    @Test
    void anUncheckedSavingsInterestNeedsACheck() {
        PremiumCase known =
                single().paper("bank_tax_statement", Map.of("savings_interest", "CHF 1"));
        known.assertReady("1", "premiums.604");
        for (String id : List.of("premiums.604", "premiums.606", "deductions.270.state")) {
            assertEquals(
                    GuideFieldState.NEEDS_CHECK,
                    known.lineWithout(id, known.value("savings_interest")).state(),
                    id);
        }
    }

    @ParameterizedTest
    @CsvSource({
        "health_premiums, reduction_included, true, premium_amount, 601",
        "health_premiums, premium_reduction, CHF 1, premium_amount, 601",
        "insurance_premium, premium_kind, ACCIDENT, premium_amount, 602",
        "insurance_premium, premium_kind, LIFE, premium_amount, 603",
        "insurance_premium, premium_kind, TEST-text, premium_kind, 602",
        "insurance_premium, premium_kind, TEST-text, premium_kind, 603",
        "insurance_premium, invoice_number, TEST-1, premium_kind, 603"
    })
    void aPaperWithoutItsPremiumIsNotLeftOut(
            String type, String field, String text, String note, String line) {
        PremiumCase known = single().health("1").paper(type, Map.of(field, text));
        assertOpen(known, "ch-zh-tax.note." + note, "premiums." + line);
    }

    /** A certificate for the accident premium alone has no health premium, and the reverse. */
    @Test
    void onePremiumOnACertificateIsEnough() {
        PremiumCase known = single().paper("health_premiums", Map.of("premiums_accident", "CHF 1"));
        known.assertEmpty("premiums.601");
        known.assertReady("1", "premiums.606");
        single().health("1").assertEmpty("premiums.602");
        single().paper("insurance_premium", LIFE).assertEmpty("premiums.602");
    }

    @Test
    void twoPapersForOnePremiumAreAQuestion() {
        PremiumCase bills =
                single().issuer("TEST-issuer")
                        .paper("insurance_premium", bill("LIFE", "TEST-1"))
                        .paper("insurance_premium", bill("LIFE", "TEST-1"));
        bills.assertTwice("2", "premiums.603");
        assertEquals(GuideFieldState.NEEDS_CHECK, bills.line("deductions.270.federal").state());

        single().issuer("TEST-issuer")
                .paper("insurance_premium", bill("LIFE", "TEST-1"))
                .paper("insurance_premium", LIFE)
                .assertTwice("2", "premiums.603");
        single().issuer("TEST-issuer").health("1").health("1").assertTwice("2", "premiums.601");
        single().issuer("TEST-issuer")
                .paper("health_premiums", Map.of("premiums_accident", "CHF 1"))
                .paper("insurance_premium", bill("ACCIDENT", "TEST-1"))
                .assertTwice("2", "premiums.602");
        single().issuer("TEST-issuer")
                .paper("bank_tax_statement", Map.of("savings_interest", "CHF 1"))
                .paper("bank_tax_statement", Map.of("savings_interest", "CHF 1"))
                .assertTwice("2", "premiums.604");
    }

    @Test
    void differentPapersAreAdded() {
        single().issuer("TEST-issuer")
                .paper("insurance_premium", bill("ACCIDENT", "TEST-1"))
                .paper("insurance_premium", bill("ACCIDENT", "TEST-2"))
                .assertReady("2", "premiums.602");
        couple().issuer("TEST-issuer")
                .paper("insurance_premium", ACCIDENT)
                .paper("insurance_premium", TestYear.PARTNER, ACCIDENT)
                .assertReady("2", "premiums.602");
        single().health("1").health("1").assertReady("2", "premiums.601");
    }

    @ParameterizedTest
    @CsvSource({
        "health_premiums, premiums_health, , , 601",
        "health_premiums, premiums_accident, , , 602",
        "insurance_premium, amount, premium_kind, ACCIDENT, 602",
        "insurance_premium, amount, premium_kind, LIFE, 603"
    })
    void aPersonOutsideTheReturnIsAQuestion(
            String type, String field, String choice, String word, String line) {
        Map<String, String> values = new HashMap<>(Map.of(field, "CHF 1"));
        if (choice != null) {
            values.put(choice, word);
        }
        assertOpen(
                single().health("1").paper(type, UNKNOWN, values),
                PremiumTexts.PERSON,
                "premiums." + line);
    }

    @Test
    void theReductionAndTheInterestOfAnotherPersonAreQuestionsToo() {
        single().health("1")
                .paper(
                        "health_premiums",
                        UNKNOWN,
                        Map.of("premium_reduction", "CHF 1", "reduction_included", "false"))
                .assertOpen(PremiumTexts.PERSON, "premiums.605");
        assertOpen(
                single().health("1")
                        .paper("bank_tax_statement", UNKNOWN, Map.of("savings_interest", "CHF 1")),
                AssetTexts.OTHER_OWNER,
                "premiums.604");
    }

    /** Only with their deduction the limit is higher too. */
    @Test
    void aChildOrASupportedPersonCountsWithTheDeduction() {
        UUID person = TestYear.id("TEST-somebody");
        PremiumCase young =
                single().person(person, "CHILD", 2009).paper("health_premiums", person, HEALTH);
        young.assertReady("1", "premiums.601");
        young.says(ChildUpkeep.ENTRY, person + "=NO")
                .assertOpen(PremiumTexts.PERSON, "premiums.601");

        PremiumCase adult =
                single().person(person, "CHILD", 2008).paper("health_premiums", person, HEALTH);
        adult.assertOpen(PremiumTexts.PERSON, "premiums.601");
        adult.says("adult_children_in_education", "0")
                .assertOpen(PremiumTexts.PERSON, "premiums.601");
        adult.says("adult_children_in_education", "1").assertReady("1", "premiums.601");

        PremiumCase other =
                single().person(person, "OTHER", 1970).paper("health_premiums", person, HEALTH);
        other.assertOpen(PremiumTexts.PERSON, "premiums.601");
        other.own("line_374", "0.00").assertOpen(PremiumTexts.PERSON, "premiums.601");
        other.own("line_374", "0.01").assertReady("1", "premiums.601");
        other.supported().assertOpen(PremiumTexts.PERSON, "premiums.601");
    }
}
