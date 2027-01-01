package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.pack.api.ChecklistItem;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.ZurichTaxPack;
import java.util.List;
import java.util.Optional;

/** Made-up papers for the checklist, and its answer in a short form. */
final class ChecklistPapers {

    static final String PREFIX = "ch-zh-tax.check.";

    private ChecklistPapers() {}

    /** One checked paper for each type of each row, and the premiums of the child. */
    static TestYear eachRow() {
        TestYear year = TestYear.single();
        for (ChecklistRow row : rowsWithPapers()) {
            if (row.id().equals("childcare")) {
                year.document(
                        new TestPaper("childcare", "childcare_statement", TestYear.CHILD)
                                .francs("costs_total", "0.01")
                                .build());
            } else {
                row.types().forEach(type -> year.document(paper(type, type).build()));
            }
        }
        return year.person(TestYear.CHILD, "CHILD")
                .document(
                        new TestPaper("child", "health_premiums", TestYear.CHILD)
                                .francs("premiums_health", "0.01")
                                .build());
    }

    /** The other rows show only what is missing. */
    static List<ChecklistRow> rowsWithPapers() {
        return ChecklistRow.ALL.stream().filter(row -> !row.showsOnlyMissing()).toList();
    }

    static TestPaper salary(String name) {
        return paper(name, "salary_certificate");
    }

    /** A checked paper of the first person with one amount. */
    static TestPaper paper(String name, String type) {
        return new TestPaper(name, type, TestYear.PRIMARY).francs(keyField(type), "0.01");
    }

    static String keyField(String type) {
        return switch (type) {
            case "salary_certificate" -> "net_salary";
            case "bank_tax_statement" -> "tax_value_total";
            case "bank_interest_statement", "life_insurance_value" -> "tax_value";
            case "health_premiums" -> "premiums_health";
            case "health_costs_overview" -> "own_share_total";
            case "medical_bill" -> "amount_total";
            case "pillar3a_certificate" -> "paid_ordinary";
            case "childcare_statement" -> "costs_total";
            case "debt_statement" -> "debt";
            default -> "amount";
        };
    }

    static DocumentFact ofNobody(DocumentFact paper) {
        return new DocumentFact(
                paper.documentId(),
                paper.documentTypeId(),
                Optional.empty(),
                paper.issuer(),
                paper.issuerChecked(),
                paper.values());
    }

    static TestYear withChild(int birthYear) {
        return TestYear.single().person(TestYear.CHILD, "CHILD", birthYear);
    }

    static YearFacts bornIn(int year) {
        return withChild(year).facts();
    }

    static List<ChecklistItem> items(YearFacts facts) {
        return new ZurichTaxPack().checklist(facts, Optional.empty());
    }

    /** With the papers of the year before. */
    static List<ChecklistItem> items(TestYear year, TestYear before) {
        YearFacts old = new YearFacts(2025, before.facts().persons(), before.facts().documents());
        return new ZurichTaxPack().checklist(year.facts(), Optional.of(old));
    }

    static List<ChecklistItem> itemsOf(List<ChecklistItem> items, String row) {
        return items.stream().filter(item -> item.nameKey().equals(PREFIX + row)).toList();
    }

    static ChecklistItem only(TestYear year, TestYear before, String row) {
        List<ChecklistItem> found = itemsOf(items(year, before), row);
        assertEquals(1, found.size(), row);
        return found.getFirst();
    }

    static DocumentFact ofPartner(String name, String type, String issuer) {
        return new TestPaper(name, type, TestYear.PARTNER)
                .francs(keyField(type), "0.01")
                .issuer(issuer)
                .build();
    }

    static List<String> ids(YearFacts facts) {
        return items(facts).stream().map(ChecklistItem::id).toList();
    }

    /** Row, state and number of papers of each item. */
    static List<String> shown(YearFacts facts) {
        return items(facts).stream()
                .map(item ->
                        item.nameKey().substring(PREFIX.length())
                                + " "
                                + item.state()
                                + " "
                                + item.documentIds().size())
                .toList();
    }

    static String state(YearFacts facts, String row) {
        List<String> states =
                items(facts).stream()
                        .filter(item -> item.nameKey().equals(PREFIX + row))
                        .map(item -> item.state().name())
                        .toList();
        assertEquals(1, states.size(), row);
        return states.getFirst();
    }
}
