package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueType;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * T-PAC-04: an equal number keeps two papers open, whatever else is different on them, and only two
 * checked different numbers prove two things (docs/spec/07, section 11, "Two papers, one amount").
 */
@Covers({"FR-80", "FR-81"})
class PaperNumberTest {

    private static final String ORDINARY = "deductions.262";
    private static final String PURCHASE = "deductions.276";
    private static final ValueType NUMBER = ValueType.IDENTIFIER;

    /** Each certificate of one contract shows the ordinary payment, beside another gap. */
    @Test
    void oneContractWithTwoGapsIsOnePayment() {
        AssetYear year = year(gap("1", "2024", "TEST-1"), gap("2", "2025", "TEST-1"));
        assertTwice(year, ORDINARY);
        assertEquals(GuideFieldState.NEEDS_CHECK, year.stateOf("deductions.260.state"));
    }

    /** Only the year of the gap was wrong on the first one. */
    @Test
    void aCorrectedCertificateIsNoSecondPurchase() {
        AssetYear year =
                year(
                        gap("1", "2024", "TEST-1").francs("paid_purchase", "0.01"),
                        gap("2", "2025", "TEST-1").francs("paid_purchase", "0.01"));
        assertTwice(year, ORDINARY);
        assertTwice(year, PURCHASE);
    }

    @Test
    void anEqualContractIsAHintAlsoIfNobodyCheckedIt() {
        assertTwice(
                unchecked("contract_last4", gap("1", "2024", "TEST-1"), gap("2", "2025", "TEST-1")),
                ORDINARY);
    }

    @Test
    void theYearOfTheGapAloneProvesNothing() {
        assertTwice(year(gap("1", "2024"), gap("2", "2025")), ORDINARY);
        assertTwice(year(gap("1", "2024", "TEST-1"), gap("2", "2025")), ORDINARY);
    }

    @Test
    void twoCheckedContractsAreTwoPayments() {
        assertBoth(year(gap("1", "2025", "TEST-1"), gap("2", "2025", "TEST-2")), ORDINARY);
        assertBoth(year(gap("1", "2024", "TEST-1"), gap("2", "2025", "TEST-2")), ORDINARY);
        assertTwice(
                unchecked("contract_last4", gap("1", "2024", "TEST-1"), gap("2", "2025", "TEST-2")),
                ORDINARY);
    }

    /** One start can be one insurance, also if the end was corrected. */
    @Test
    void twoInsurancesWithOneEqualYearAreAQuestion() {
        List<String> twice = List.of("paper_twice", "paper_twice");
        TestPaper first = policy("1", "1960", "1970");
        assertEquals(twice, notes(year(first, policy("2", "1960", "1971")), ListColumn.INSURANCE));
        assertEquals(twice, notes(year(first, policy("2", "1961", "1970")), ListColumn.INSURANCE));
        AssetYear two = year(first, policy("2", "1961", "1971"));
        assertEquals(List.of("", ""), notes(two, ListColumn.INSURANCE));
        assertBoth(two, "assets.406");
    }

    /** A bank gives each tax statement an ID of its own. */
    @Test
    void oneStatementIsOneAlsoBesideAnotherClient() {
        String line = "premiums.604";
        assertTwice(
                year(statement("1", "TEST-1", "TEST-a"), statement("2", "TEST-1", "TEST-b")), line);
        assertBoth(
                year(statement("1", "TEST-1", "TEST-a"), statement("2", "TEST-2", "TEST-b")), line);
        // A corrected statement has an ID of its own too.
        assertTwice(
                year(statement("1", "TEST-1", "TEST-a"), statement("2", "TEST-2", "TEST-a")), line);
    }

    /** The account of the other paper can be the row whose number nobody read. */
    @Test
    void aRowWithoutItsNumberCanBeTheOtherPaper() {
        String type = "bank_interest_statement";
        String[] known = {"tax_value@1=1.00", "account_last4@1=0001", "tax_value@2=1.00"};
        String[] whole =
                Stream.concat(Stream.of(known), Stream.of("account_last4@2=0002"))
                        .toArray(String[]::new);
        AssetYear open =
                AssetYear.couple()
                        .issuer("TEST-bank")
                        .paper(type, known)
                        .paper(type, "tax_value=1.00", "account_last4=0003");
        assertEquals(
                List.of("paper_twice", "paper_twice", "paper_twice"),
                notes(open, ListColumn.TAX_VALUE));

        AssetYear three =
                AssetYear.couple()
                        .issuer("TEST-bank")
                        .paper(type, whole)
                        .paper(type, "tax_value=1.00", "account_last4=0003");
        assertEquals(
                List.of("bank_account", "bank_account", "bank_account"),
                notes(three, ListColumn.TAX_VALUE));
    }

    private static List<String> notes(AssetYear year, ListColumn column) {
        return year.list(column).stream().map(AssetYear::note).toList();
    }

    /** The certificate of the year and that of one month can have two starts and two kinds. */
    @Test
    void aKindOrADateAloneProvesNothing() {
        assertTwice(year(daily("1", "ILLNESS"), daily("2", "MATERNITY")), "income.142");
        assertTwice(
                year(donation("1", "2026-01-01"), donation("2", "2026-12-31")),
                "deductions.284.state");
        assertTwice(
                year(job("1", "2026-01-01", "2026-12-31"), job("2", "2026-07-01", "2026-12-31")),
                "income.102");
        assertBoth(
                year(job("1", "2026-01-01", "2026-06-30"), job("2", "2026-07-01", "2026-12-31")),
                "income.102");
    }

    /** One bill that two kinds send to two lines. */
    @Test
    void oneNumberAtTwoLinesIsAQuestionAtBoth() {
        AssetYear premiums =
                year(premium("1", "LIFE", "TEST-1"), premium("2", "ACCIDENT", "TEST-1"));
        assertTwice(premiums, "premiums.602");
        assertTwice(premiums, "premiums.603");

        AssetYear two = year(premium("1", "LIFE", "TEST-1"), premium("2", "ACCIDENT", "TEST-2"));
        assertReady(two, "premiums.602");
        assertReady(two, "premiums.603");
    }

    /** The overview of the insurer has this bill already, by one of the two answers. */
    @Test
    void oneBillWithTwoAnswersAboutTheOverviewIsAQuestion() {
        for (String line : List.of("health.302", "health.308")) {
            assertTwice(year(bill("1", "false", "TEST-1"), bill("2", "true", "TEST-1")), line);
            assertReady(year(bill("1", "false", "TEST-1"), bill("2", "true", "TEST-2")), line);
        }
    }

    @Test
    void oneContractOfTwoPersonsIsAQuestionAtBothLines() {
        AssetYear same =
                year(
                        ordinary("1", TestYear.PRIMARY, "TEST-1"),
                        ordinary("2", TestYear.PARTNER, "TEST-1"));
        assertTwice(same, ORDINARY);
        assertTwice(same, "deductions.263");

        AssetYear two =
                year(
                        ordinary("1", TestYear.PRIMARY, "TEST-1"),
                        ordinary("2", TestYear.PARTNER, "TEST-2"));
        assertReady(two, ORDINARY);
        assertReady(two, "deductions.263");
    }

    /** One certificate for the ordinary payment and one for the purchase: each amount is once. */
    @Test
    void twoAmountsOfOneContractOnTwoPapersAreNotOne() {
        TestPaper purchase =
                new TestPaper("2", "pillar3a_certificate", TestYear.PRIMARY)
                        .issuer("TEST issuer")
                        .francs("paid_purchase", "0.01")
                        .word("purchase_for_year", ValueType.YEAR, "2025")
                        .word("contract_last4", NUMBER, "TEST-1");
        AssetYear year = year(ordinary("1", TestYear.PRIMARY, "TEST-1"), purchase);
        assertReady(year, ORDINARY);
        assertReady(year, PURCHASE);
    }

    private static AssetYear year(TestPaper... papers) {
        AssetYear year = AssetYear.couple();
        List.of(papers).forEach(paper -> year.document(paper.build()));
        return year;
    }

    /** Nobody checked this field on the last paper. */
    private static AssetYear unchecked(String field, TestPaper first, TestPaper last) {
        DocumentFact paper = last.build();
        return year(first)
                .document(
                        new DocumentFact(
                                paper.documentId(),
                                paper.documentTypeId(),
                                paper.personId(),
                                paper.issuer(),
                                paper.values().stream()
                                        .map(value ->
                                                Paper.isField(value, field)
                                                        ? TestValues.unchecked(value)
                                                        : value)
                                        .toList()));
    }

    private static void assertTwice(AssetYear year, String line) {
        GuideField found = year.guide().get(line);
        assertEquals(GuideFieldState.NEEDS_CHECK, found.state(), line);
        assertEquals("paper_twice", AssetYear.note(found), line);
        assertNotEquals("-", AssetYear.digits(found), line);
    }

    private static void assertReady(AssetYear year, String line) {
        GuideField found = year.guide().get(line);
        assertEquals(GuideFieldState.READY, found.state(), line + " " + found.noteKey());
    }

    /** Both papers are in the sum, and no note says that they can be one. */
    private static void assertBoth(AssetYear year, String line) {
        assertReady(year, line);
        List<UUID> used = year.guide().get(line).valueIds();
        long papers =
                year.facts().documents().stream()
                        .filter(paper ->
                                paper.values().stream()
                                        .map(ValueFact::valueId)
                                        .anyMatch(used::contains))
                        .count();
        assertEquals(2, papers, line);
    }

    private static TestPaper gap(String name, String gap, String... contract) {
        TestPaper paper =
                new TestPaper(name, "pillar3a_certificate", TestYear.PRIMARY)
                        .issuer("TEST issuer")
                        .francs("paid_ordinary", "0.01")
                        .word("purchase_for_year", ValueType.YEAR, gap);
        List.of(contract).forEach(number -> paper.word("contract_last4", NUMBER, number));
        return paper;
    }

    private static TestPaper ordinary(String name, UUID person, String contract) {
        return new TestPaper(name, "pillar3a_certificate", person)
                .issuer("TEST issuer")
                .francs("paid_ordinary", "0.01")
                .word("contract_last4", NUMBER, contract);
    }

    /** An amount below half a franc is 0 in a list, and 0 is in no sum twice. */
    private static TestPaper policy(String name, String start, String end) {
        return new TestPaper(name, "life_insurance_value", TestYear.PRIMARY)
                .issuer("TEST issuer")
                .francs("tax_value", "1.00")
                .word("start_year", ValueType.YEAR, start)
                .word("end_year", ValueType.YEAR, end);
    }

    private static TestPaper statement(String name, String id, String client) {
        return new TestPaper(name, "bank_tax_statement", TestYear.PRIMARY)
                .issuer("TEST issuer")
                .francs("savings_interest", "0.01")
                .word("statement_id", NUMBER, id)
                .word("client_last4", NUMBER, client);
    }

    private static TestPaper daily(String name, String kind) {
        return IncomePapers.allowance(name, TestYear.PRIMARY, kind, "true", "0.01")
                .issuer("TEST issuer");
    }

    private static TestPaper donation(String name, String date) {
        return new TestPaper(name, "donation_receipt", TestYear.PRIMARY)
                .issuer("TEST issuer")
                .francs("amount", "0.01")
                .word("date", ValueType.DATE, date)
                .word("receiver_kind", ValueType.TEXT, "PARTY");
    }

    private static TestPaper job(String name, String from, String to) {
        return IncomePapers.paper(name, 102, TestYear.PRIMARY, "0.01")
                .issuer("TEST issuer")
                .francs("source_tax", "0.00")
                .word("period_from", ValueType.DATE, from)
                .word("period_to", ValueType.DATE, to);
    }

    private static TestPaper premium(String name, String kind, String number) {
        return new TestPaper(name, "insurance_premium", TestYear.PRIMARY)
                .issuer("TEST issuer")
                .francs("amount", "0.01")
                .word("premium_kind", ValueType.TEXT, kind)
                .word("invoice_number", NUMBER, number);
    }

    private static TestPaper bill(String name, String listed, String number) {
        return new TestPaper(name, "medical_bill", TestYear.PRIMARY)
                .issuer("TEST issuer")
                .francs("amount_total", "0.01")
                .francs("amount_reimbursed", "0.00")
                .word("cost_group", ValueType.TEXT, "DENTIST")
                .word("in_insurer_overview", ValueType.YES_NO, listed)
                .word("invoice_number", NUMBER, number);
    }
}
