package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.PensionAsserts.assertAmount;
import static docvault.pack.chzhtax.rules.PensionAsserts.assertDoubt;
import static docvault.pack.chzhtax.rules.PensionAsserts.assertReady;
import static docvault.pack.chzhtax.rules.PensionCase.money;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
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
