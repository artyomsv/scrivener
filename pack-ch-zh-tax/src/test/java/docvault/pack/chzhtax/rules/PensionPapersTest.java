package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.PensionAsserts.assertAmount;
import static docvault.pack.chzhtax.rules.PensionAsserts.assertDoubt;
import static docvault.pack.chzhtax.rules.PensionAsserts.assertReady;
import static docvault.pack.chzhtax.rules.PensionAsserts.salary;
import static docvault.pack.chzhtax.rules.PensionAsserts.withoutFund;
import static docvault.pack.chzhtax.rules.PensionCase.CENT;
import static docvault.pack.chzhtax.rules.PensionCase.INCOME;
import static docvault.pack.chzhtax.rules.PensionCase.SMALL;
import static docvault.pack.chzhtax.rules.PensionCase.money;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-04: the rules C14, C15, C19 and C23 with a paper that is not complete or there twice. */
@Covers({"FR-80", "FR-81"})
class PensionPapersTest {

    private static final BigDecimal ONE = BigDecimal.ONE;
    private static final BigDecimal TWO = new BigDecimal("2");
    private static final String CERTIFICATE = "pillar3a_certificate";
    private static final String PURCHASE = "pension_fund_purchase";
    private static final String LINE_280 = "deductions.280.state";

    private static void assertOpen(String note, GuideField line) {
        assertDoubt(note, line);
        assertEquals(Optional.empty(), line.amount());
    }

    /** Else the deduction would be too low, and nobody would see it. */
    @Test
    void aCertificateWithoutItsAmountIsNotLeftOut() {
        for (PensionCase known :
                List.of(PensionCase.single(), PensionCase.single().ordinary(ONE))) {
            known.paper(CERTIFICATE, TestYear.PRIMARY, Map.of());
            assertOpen(GuideNotes.ANSWER_MISSING, known.line("deductions.262"));
            assertEquals(Optional.empty(), known.line("deductions.260.state").amount());
        }
        for (PensionCase known :
                List.of(PensionCase.single(), PensionCase.single().fundPurchase(ONE))) {
            known.paper(PURCHASE, TestYear.PRIMARY, Map.of());
            assertOpen(GuideNotes.ANSWER_MISSING, known.line(LINE_280));
        }
    }

    /** A certificate for a purchase alone has no ordinary contribution, and the reverse. */
    @Test
    void oneAmountOnACertificateIsEnough() {
        assertEquals(
                GuideFieldState.EMPTY,
                PensionCase.single().purchase(ONE, "2025").line("deductions.262").state());
        assertReady(ONE, PensionCase.single().purchase(ONE, "2025").line("deductions.276"));
        assertEquals(
                GuideFieldState.EMPTY,
                PensionCase.single().ordinary(ONE).line("deductions.276").state());
    }

    @ParameterizedTest
    @CsvSource({"TEST-1, TEST-1, true", "TEST-1, TEST-2, false", ", TEST-2, true"})
    void onlyAnotherContractMakesTwoCertificates(String first, String second, boolean twice) {
        PensionCase known = PensionCase.single().issuer("TEST-issuer");
        certificate(known, first);
        certificate(known, second);
        GuideField line = known.line("deductions.262");
        if (twice) {
            assertDoubt(GuideNotes.PAPER_TWICE, line);
            assertAmount(TWO, line);
            assertEquals(GuideFieldState.NEEDS_CHECK, known.line("deductions.260.state").state());
        } else {
            assertReady(TWO, line);
        }
    }

    private static void certificate(PensionCase known, String contract) {
        known.paper(
                CERTIFICATE,
                TestYear.PRIMARY,
                contract == null
                        ? Map.of("paid_ordinary", money(ONE))
                        : Map.of("paid_ordinary", money(ONE), "contract_last4", contract));
    }

    @Test
    void twoPurchasesAtOnePensionFundAreAQuestion() {
        GuideField line =
                PensionCase.single()
                        .issuer("TEST-issuer")
                        .fundPurchase(ONE)
                        .fundPurchase(ONE)
                        .line(LINE_280);
        assertDoubt(GuideNotes.PAPER_TWICE, line);
        assertAmount(TWO, line);

        PensionCase couple = PensionCase.couple().issuer("TEST-issuer").fundPurchase(ONE);
        couple.paper(PURCHASE, TestYear.PARTNER, Map.of("amount", money(ONE)));
        assertReady(TWO, couple.line(LINE_280));
    }

    @Test
    void aPurchaseOfAnotherPersonIsAQuestion() {
        for (UUID person : List.of(TestYear.CHILD, TestYear.id("TEST-unknown"))) {
            PensionCase known = PensionCase.single().fundPurchase(ONE);
            known.paper(PURCHASE, person, Map.of("amount", money(ONE)));
            assertOpen(AssetTexts.OTHER_OWNER, known.line(LINE_280));
        }
    }

    /** Else both adults would get the deduction. */
    @Test
    void aCertificateOfAnotherPersonCountsForNobody() {
        for (UUID person : List.of(TestYear.CHILD, TestYear.id("TEST-unknown"))) {
            PensionCase known = PensionCase.couple().ordinary(ONE);
            known.paper(CERTIFICATE, person, Map.of("paid_ordinary", money(ONE)));
            for (String line : List.of("262", "263", "260.state", "261.federal")) {
                assertOpen(AssetTexts.OTHER_OWNER, known.line("deductions." + line));
            }
            assertEquals(GuideFieldState.EMPTY, known.line("deductions.276").state());

            known.paper(
                    CERTIFICATE,
                    person,
                    Map.of("paid_purchase", money(ONE), "purchase_for_year", "2025"));
            for (String line : List.of("276", "278", "264.state")) {
                assertOpen(AssetTexts.OTHER_OWNER, known.line("deductions." + line));
            }
        }
    }

    /** For example a part and the total. A purchase for each of two years is no question. */
    @Test
    void twoAmountsOnOneCertificateAreAQuestion() {
        PensionCase ordinary =
                PensionCase.single()
                        .paper(
                                certificate()
                                        .francs("paid_ordinary", "1")
                                        .francs("paid_ordinary", "1"));
        assertDoubt(GuideNotes.PAPER_TWICE, ordinary.line("deductions.262"));
        assertAmount(TWO, ordinary.line("deductions.262"));

        for (String year : List.of("2024", "2025")) {
            GuideField line =
                    PensionCase.single()
                            .paper(
                                    certificate()
                                            .francs("paid_purchase", "1")
                                            .francs("paid_purchase", "1")
                                            .word("purchase_for_year", ValueType.YEAR, "2025")
                                            .word("purchase_for_year", ValueType.YEAR, year))
                            .line("deductions.276");
            if (year.equals("2025")) {
                assertDoubt(GuideNotes.PAPER_TWICE, line);
                assertAmount(TWO, line);
            } else {
                assertReady(TWO, line);
            }
        }
    }

    /** A wrong reading of a year must not hide a part beside its total. */
    @Test
    void onlyACheckedYearMakesTwoPurchasesOnOneCertificate() {
        PensionCase known =
                PensionCase.single()
                        .paper(
                                certificate()
                                        .francs("paid_purchase", "1")
                                        .francs("paid_purchase", "1")
                                        .word("purchase_for_year", ValueType.YEAR, "2024")
                                        .word("purchase_for_year", ValueType.YEAR, "2025"));
        assertReady(TWO, known.line("deductions.276"));
        assertDoubt(
                GuideNotes.PAPER_TWICE,
                known.lineWithout("deductions.276", known.values().getLast()));
    }

    /**
     * The purchase counts only beside the full ordinary payment, and one cent of it is there twice.
     */
    @Test
    void anOrdinaryPaymentThatIsMaybeTwiceDoesNotProveTheFullPayment() {
        for (String contract : List.of("TEST-1", "TEST-2")) {
            PensionCase known =
                    PensionCase.single()
                            .paper(
                                    contract("1", "TEST-1")
                                            .francs(
                                                    "paid_ordinary",
                                                    SMALL.subtract(CENT).toPlainString())
                                            .francs("paid_purchase", "1")
                                            .word("purchase_for_year", ValueType.YEAR, "2025"))
                            .paper(contract("2", contract).francs("paid_ordinary", "0.01"));
            for (String line : List.of("deductions.264.state", "deductions.264.federal")) {
                if (contract.equals("TEST-1")) {
                    assertDoubt(GuideNotes.PAPER_TWICE, known.line(line));
                    assertAmount(ONE, known.line(line));
                } else {
                    assertReady(ONE, known.line(line));
                }
            }
            // An own amount stands for the papers, so nobody asks about them.
            assertReady(ONE, known.own("line_262", SMALL).line("deductions.264.state"));
        }
    }

    private static TestPaper contract(String name, String number) {
        return new TestPaper(name, CERTIFICATE, TestYear.PRIMARY)
                .issuer("TEST-issuer")
                .word("contract_last4", ValueType.IDENTIFIER, number);
    }

    /** A purchase is a contribution to a pension fund too. */
    @Test
    void aPurchaseAgainstTheAnswerIsFound() {
        List<PensionCase> contradictions =
                List.of(
                        withoutFund(SMALL, INCOME).fundPurchase(CENT),
                        withoutFund(SMALL, INCOME)
                                .paper("pension_fund_purchase", TestYear.PRIMARY, Map.of()),
                        withoutFund(SMALL, INCOME).own("line_280", CENT),
                        salary(withoutFund(SMALL, INCOME), "pension_fund_purchase", CENT));
        for (PensionCase known : contradictions) {
            assertDoubt(PensionTexts.FUND_CONTRADICTS, known.line("deductions.260.state"));
        }

        assertReady(
                SMALL,
                withoutFund(SMALL, INCOME)
                        .fundPurchase(BigDecimal.ZERO)
                        .own("line_280", BigDecimal.ZERO)
                        .line("deductions.260.state"));
        // The amount can be of the other person, who has a pension fund.
        PensionCase both =
                PensionCase.couple()
                        .says("pension_fund_p1", "NO")
                        .ordinary(SMALL)
                        .own("line_280", CENT);
        assertReady(SMALL, both.line("deductions.260.state"));
    }

    private static TestPaper certificate() {
        return new TestPaper("certificate", CERTIFICATE, TestYear.PRIMARY);
    }

    @Test
    void twoChildcarePapersOfOneProviderForOneChildAreAQuestion() {
        ChildYear same =
                ChildYear.couple()
                        .born(2013, 2014)
                        .issuer("TEST-issuer")
                        .paper(ChildYear.child(2013), "0.50")
                        .paper(ChildYear.child(2013), "0.50");
        ChildYear different =
                ChildYear.couple()
                        .born(2013, 2014)
                        .issuer("TEST-issuer")
                        .paper(ChildYear.child(2013), "0.50")
                        .paper(ChildYear.child(2014), "0.50");
        for (String id : ChildAsserts.CHILDCARE) {
            GuideField line = same.line(id);
            assertDoubt(GuideNotes.PAPER_TWICE, line);
            assertAmount(ONE, line);
            ChildAsserts.assertReady("1", different.line(id));
        }
    }
}
