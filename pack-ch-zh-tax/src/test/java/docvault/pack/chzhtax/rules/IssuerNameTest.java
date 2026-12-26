package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideFieldState;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-04: two spellings of one issuer must not hide that a paper is there twice. */
@Covers({"FR-80", "FR-81"})
class IssuerNameTest {

    @ParameterizedTest
    @CsvSource({
        "TEST-bank, test-Bank AG, true",
        "TEST-bank AG, TEST-bank SA, true",
        "TESTBANK, Test Bank, true",
        "TKB, Test Kantonalbank, true",
        "TKB, Musterer Kantonalbank, false",
        "TKBX, Test Kantonalbank, false",
        "Bank TEST, TEST-bank, true",
        "TEST Bänk, TEST Bank, true",
        "TEST Zuercher, TEST Zürcher, true",
        "TEST Zurcher, TEST Zürcher, true",
        "Kantonalbank Tèstürich, Testurcher Kantonalbank, true",
        "TEST-bank, TEST-insurer, false",
        "TEST-1-bank, TEST-2-bank, false",
        "TEST-1-bank, TEST-10-bank, false",
        "'', TEST-bank, true"
    })
    void twoSpellingsCanBeOneIssuer(String one, String other, boolean same) {
        assertEquals(same, IssuerName.canBeOne(one, other));
        assertEquals(same, IssuerName.canBeOne(other, one));
    }

    /** The ID of a checklist item holds this form, so a later change would lose marks. */
    @ParameterizedTest
    @CsvSource({
        "TEST Bank S.A., TEST Bank SA",
        "TEST Bank S.A, TEST Bank",
        "TEST Bank A.G., TEST Bank AG",
        "TEST Bank G.m.b.H., TEST Bank GmbH",
        "TEST Bank S.à r.l., TEST Bank Sàrl",
        "TEST Bank S.A.R.L., TEST Bank",
        "TEST Bank S. A., TEST Bank",
        "TEST Bank (S.A.), TEST Bank",
        "TEST Bank/S.A., TEST Bank",
        "S.A. TEST Bank, TEST Bank",
        "TEST Bank S. A, TEST Bank",
        "TEST Bank (S. A.), TEST Bank",
        "TEST Bank A. G., TEST Bank",
        "TEST Bank G. m. b. H., TEST Bank",
        "TEST Bank S. à r. l., TEST Bank",
        "TEST & Cie. S.A., TEST & Cie. SA",
        "TEST & Cie. S. A., TEST & Cie. SA",
        "TEST & Co. A.G., TEST & Co. AG",
        "S.A.S TEST, S.A.S. TEST",
        "SA TEST Bank, TEST Bank",
        "TEST Bruecke, TEST Brücke",
        "TEST Bruecke, TEST Bru\u0308cke",
        "TEST BAECKEREI MOEWE, TEST Bäckerei Möwe",
        "TEST Bánk, TEST Bank",
        "TEST-Bank, test bank"
    })
    void anotherFormIsTheSameName(String one, String other) {
        assertEquals(IssuerName.folded(one), IssuerName.folded(other));
    }

    @ParameterizedTest
    @CsvSource({
        "TEST Bauer, TEST Baur",
        "TEST Michael, TEST Michal",
        "TEST Joe, TEST Jo",
        "TEST AEK, TEST AK",
        "TEST Zurcher, TEST Zürcher",
        "TEST S.B. Bank, TEST Bank",
        "S. A. TEST, TEST",
        "A. G. TEST, TEST",
        "TEST S. A. Name, TEST Name",
        "TEST S A, TEST",
        "S. A. B. TEST, B. TEST",
        "B. S. A. TEST, B. TEST",
        "TEST Bank A, TEST Bank B"
    })
    void twoNamesStayTwo(String one, String other) {
        assertNotEquals(IssuerName.folded(one), IssuerName.folded(other));
    }

    /** The bank writes its short name on one paper and its full name on the other. */
    @Test
    void aShortNameDoesNotHideADoublePaper() {
        AssetYear year =
                AssetYear.couple()
                        .issuer("TKB")
                        .paper("bank_interest_statement", "tax_value=1.00")
                        .issuer("Test Kantonalbank")
                        .paper("bank_tax_statement", "tax_value_total=1.00");
        assertEquals(GuideFieldState.NEEDS_CHECK, year.stateOf("securities.400"));
        assertEquals(
                List.of("paper_twice", "paper_twice"),
                year.list(ListColumn.TAX_VALUE).stream().map(AssetYear::note).toList());
    }
}
