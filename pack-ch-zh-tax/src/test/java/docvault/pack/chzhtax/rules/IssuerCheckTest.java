package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.OverviewPapers.overview;
import static docvault.pack.chzhtax.rules.OverviewPapers.totals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.Overview;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** T-PAC-02: a name that nobody checked can be each name (docs/spec/07, sections 9.1 and 11). */
@Covers("FR-87")
class IssuerCheckTest {

    @Test
    void oneUncheckedNameDoesNotTellTwoSalariesApart() {
        Overview found =
                overview(
                        salary("1", "TEST aaa").build(),
                        salary("2", "TEST bbb").uncheckedIssuer().build());

        assertEquals(Map.of(), totals(found));
        assertEquals(2, found.uncheckedValues());
    }

    @Test
    void twoCheckedNamesTellTwoSalariesApart() {
        Overview found =
                overview(salary("1", "TEST aaa").build(), salary("2", "TEST bbb").build());

        assertEquals(Map.of("income_work", new BigDecimal("0.02")), totals(found));
        assertEquals(0, found.uncheckedValues());
    }

    private static TestPaper salary(String name, String issuer) {
        return new TestPaper(name, "salary_certificate", TestYear.PRIMARY)
                .issuer(issuer)
                .francs("net_salary", "0.01");
    }
}
