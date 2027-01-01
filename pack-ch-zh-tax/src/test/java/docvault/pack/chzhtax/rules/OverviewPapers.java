package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Overview;
import docvault.pack.api.OverviewSection;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import docvault.pack.chzhtax.ZurichTaxPack;
import docvault.pack.chzhtax.rules.OverviewRow.Part;
import docvault.pack.chzhtax.rules.Paper.Choice;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Made-up papers for the overview, and what the tests ask about it. */
final class OverviewPapers {

    private OverviewPapers() {}

    static Overview overview(DocumentFact... papers) {
        TestYear year = TestYear.couple();
        List.of(papers).forEach(year::document);
        return new ZurichTaxPack().overview(year.facts());
    }

    static OverviewSection section(Overview overview, String shortId) {
        return overview.sections().stream()
                .filter(section -> section.id().equals(OverviewRules.PREFIX + shortId))
                .findFirst()
                .orElseThrow();
    }

    /** The sections that have a total, by their short ID. */
    static Map<String, BigDecimal> totals(Overview overview) {
        return overview.sections().stream()
                .filter(section -> section.total().isPresent())
                .collect(
                        Collectors.toMap(
                                section -> section.id().substring(OverviewRules.PREFIX.length()),
                                section -> section.total().orElseThrow().amount()));
    }

    /** The facts of a household with a child. */
    static Overview family(int birthYear, DocumentFact... papers) {
        TestYear year = TestYear.couple().person(TestYear.CHILD, "CHILD", birthYear);
        List.of(papers).forEach(year::document);
        return new ZurichTaxPack().overview(year.facts());
    }

    /**
     * A checked paper that fits the section, with 0.02 in each field and 0.01 to take off. It has
     * the amounts of the other sections too, so nothing is missing on it.
     */
    static DocumentFact complete(String issuer, Part part) {
        return complete(issuer, part, "0.02");
    }

    static DocumentFact complete(String issuer, Part part, String amount) {
        TestPaper paper =
                new TestPaper(issuer + part.type(), part.type(), TestYear.PRIMARY)
                        .issuer("TEST " + issuer);
        OverviewRow.ALL.stream()
                .flatMap(row -> row.parts().stream())
                .filter(other -> other.type().equals(part.type()))
                .flatMap(other -> other.fields().stream())
                .forEach(field -> paper.francs(field, amount));
        part.choices().forEach(choice -> word(paper, choice));
        part.less()
                .ifPresent(less -> {
                    paper.francs(less.field(), "0.01");
                    less.choices().forEach(choice -> word(paper, choice));
                });
        return paper.build();
    }

    private static void word(TestPaper paper, Choice choice) {
        paper.word(choice.field(), ValueType.YES_NO, choice.words().getFirst());
    }

    static DocumentFact unchecked(DocumentFact paper) {
        return with(paper, paper.values().stream().map(TestValues::unchecked).toList());
    }

    /** Only this field has no check. */
    static DocumentFact unchecked(DocumentFact paper, String field) {
        return with(
                paper,
                paper.values().stream()
                        .map(value ->
                                Paper.isField(value, field) ? TestValues.unchecked(value) : value)
                        .toList());
    }

    static DocumentFact withCalculated(DocumentFact paper, String field) {
        ValueFact value =
                new ValueFact(
                        TestYear.id("TEST-calculated"),
                        "ch-zh-tax." + field,
                        ValueType.MONEY,
                        "0.02",
                        TestValues.francs("0.02"),
                        ValueState.CALCULATED,
                        Optional.empty(),
                        Optional.empty());
        return with(paper, Stream.concat(paper.values().stream(), Stream.of(value)).toList());
    }

    private static DocumentFact with(DocumentFact paper, List<ValueFact> values) {
        return new DocumentFact(
                paper.documentId(),
                paper.documentTypeId(),
                paper.personId(),
                paper.issuer(),
                paper.issuerChecked(),
                values);
    }
}
