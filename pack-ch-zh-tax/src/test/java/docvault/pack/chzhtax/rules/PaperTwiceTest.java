package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.EducationPapers.answered;
import static docvault.pack.chzhtax.rules.IncomePapers.empty;
import static docvault.pack.chzhtax.rules.IncomePapers.francs;
import static docvault.pack.chzhtax.rules.IncomePapers.guide;
import static docvault.pack.chzhtax.rules.IncomePapers.paper;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueType;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T-PAC-04: two papers can show the same money (docs/spec/07, section 11, rules C02, C03, C20). */
@Covers({"FR-80", "FR-81"})
class PaperTwiceTest {

    private static final String ISSUER = "TEST-issuer";

    private static TestYear two(TestPaper one, TestPaper other) {
        return TestYear.couple().document(one.build()).document(other.build());
    }

    private static TestPaper bill(String name, UUID person, String number) {
        return new TestPaper(name, "education_cost", person)
                .issuer(ISSUER)
                .francs("amount", "0.50")
                .francs("paid_by_others", "0.00")
                .word("invoice_number", ValueType.IDENTIFIER, number);
    }

    private static TestYear bills(TestPaper one, TestPaper other) {
        return answered().document(one.build()).document(other.build());
    }

    /** The sum stays visible, and a person must look at it. */
    private static void assertTwice(String amount, GuideField line) {
        assertEquals(GuideFieldState.NEEDS_CHECK, line.state(), line.id());
        assertEquals(Optional.of(GuideNotes.PAPER_TWICE), line.noteKey(), line.id());
        assertEquals(francs(amount), line.amount(), line.id());
    }

    private static void assertReady(String amount, GuideField line) {
        assertEquals(GuideFieldState.READY, line.state(), line.id() + " " + line.noteKey());
        assertEquals(francs(amount), line.amount(), line.id());
    }

    @ParameterizedTest
    @ValueSource(ints = {102, 140, 142})
    void twoPapersOfOneIssuerAndOnePersonAreAQuestion(int code) {
        TestPaper one = paper("1", code, TestYear.PRIMARY, "0.50").issuer(ISSUER);
        assertTwice(
                "1",
                guide(two(one, paper("2", code, TestYear.PRIMARY, "0.50").issuer(ISSUER)))
                        .get("income." + code));
        assertReady(
                "1",
                guide(two(one, paper("2", code, TestYear.PRIMARY, "0.50").issuer("TEST-other")))
                        .get("income." + code));

        TestYear couple = two(one, paper("2", code, TestYear.PARTNER, "0.50").issuer(ISSUER));
        assertReady("1", guide(couple).get("income." + code));
        assertReady("1", guide(couple).get("income." + (code + 1)));
    }

    @ParameterizedTest
    @CsvSource({
        "TEST-issuer, test-issuer AG, true",
        "TEST-issuer AG, TEST-issuer, true",
        "TEST-issuer, '', true",
        "TEST-issuer A, TEST-issuer B, false"
    })
    void anotherSpellingOfTheIssuerIsNoOtherIssuer(String first, String second, boolean twice) {
        TestYear year =
                two(
                        paper("1", 140, TestYear.PRIMARY, "0.50").issuer(first),
                        paper("2", 140, TestYear.PRIMARY, "0.50").issuer(second));
        GuideField line = guide(year).get("income.140");
        if (twice) {
            assertTwice("1", line);
        } else {
            assertReady("1", line);
        }
    }

    @Test
    void onlyACheckedNumberTellsTwoBillsApart() {
        GuideField same =
                EducationPapers.guide(
                                bills(
                                        bill("1", TestYear.PRIMARY, "TEST-1"),
                                        bill("2", TestYear.PRIMARY, "TEST- 1")))
                        .get("education.2900");
        assertTwice("1", same);

        TestYear different =
                bills(bill("1", TestYear.PRIMARY, "TEST-1"), bill("2", TestYear.PRIMARY, "TEST-2"));
        assertReady("1", EducationPapers.guide(different).get("education.2900"));
        assertReady("0", EducationPapers.guide(different).get("education.2901"));

        ValueFact number = different.values().getLast();
        assertEquals("ch-zh-tax.invoice_number", number.fieldId());
        assertTwice(
                "1",
                TestRules.guide(
                                EducationPapers.CONFIRMED,
                                different.unchecked(number.valueId()),
                                different.entries())
                        .get("education.2900"));
    }

    /** Each person has a line, and the costs of one bill would be in both. */
    @Test
    void oneBillOfTwoPersonsIsAQuestion() {
        TestYear same =
                bills(bill("1", TestYear.PRIMARY, "TEST-1"), bill("2", TestYear.PARTNER, "TEST-1"));
        assertTwice("1", EducationPapers.guide(same).get("education.2900"));

        TestYear two =
                bills(bill("1", TestYear.PRIMARY, "TEST-1"), bill("2", TestYear.PARTNER, "TEST-2"));
        assertReady("1", EducationPapers.guide(two).get("education.2900"));
    }

    /** Without a common day. Two starts alone can be the year and one month of it. */
    @Test
    void twoTimesWithOneEmployerAreTwoSideJobs() {
        TestYear year =
                two(
                        paper("1", 102, TestYear.PRIMARY, "0.50")
                                .issuer(ISSUER)
                                .word("period_from", ValueType.DATE, "2026-01-01")
                                .word("period_to", ValueType.DATE, "2026-01-01"),
                        paper("2", 102, TestYear.PRIMARY, "0.50")
                                .issuer(ISSUER)
                                .word("period_from", ValueType.DATE, "2026-01-02")
                                .word("period_to", ValueType.DATE, "2026-01-02"));
        assertReady("1", guide(year).get("income.102"));
    }

    /** A daily allowance and a family allowance are never the same money. */
    @Test
    void papersOfTwoTypesAreNotOne() {
        TestYear year =
                two(
                        IncomePapers.allowance("1", TestYear.PRIMARY, "SERVICE", "true", "0.50")
                                .issuer(ISSUER),
                        empty("2", 142, TestYear.PRIMARY).francs("amount", "0.50").issuer(ISSUER));
        assertReady("1", guide(year).get("income.142"));
    }
}
