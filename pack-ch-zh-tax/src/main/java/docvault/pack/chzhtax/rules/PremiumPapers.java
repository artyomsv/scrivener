package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The lines 601 to 603: the sum of what the papers of the year show. */
record PremiumPapers(LineInputs inputs) implements Formula {

    private static final String HEALTH = "premiums_health";
    private static final String ACCIDENT = "premiums_accident";

    @Override
    public String lineId() {
        return "ch-zh-tax.line." + inputs.line();
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        PremiumPersons persons = new PremiumPersons(facts, entries);
        List<DocumentFact> papers = new ArrayList<>();
        List<ValueFact> paid = new ArrayList<>();
        boolean twice = false;
        for (DocumentFact document : facts.documents()) {
            for (Paper paper : inputs.papers()) {
                if (!isForThisLine(paper, document)) {
                    continue;
                }
                List<ValueFact> values = paper.values(document);
                Optional<String> doubt = doubt(persons, paper, document, values);
                if (doubt.isPresent()) {
                    return new Result(List.of(), doubt);
                }
                papers.add(document);
                paid.addAll(values);
                twice |=
                        !Fault.is("premium_two_amounts")
                                && SamePaper.isTwiceOn(document, paper.field());
            }
        }
        return sum(paid, twice || isMaybeTwice(papers));
    }

    /** With a doubt about two papers the sum stays visible, so the user can compare it. */
    static Result sum(List<ValueFact> paid, boolean twice) {
        if (!ReturnFacts.areUsable(paid)) {
            return new Result(List.of(), Optional.of(PensionTexts.AMOUNT_UNUSABLE));
        }
        if (paid.isEmpty()) {
            return new Result(List.of(), Optional.empty());
        }
        Steps steps = new Steps();
        steps.round(steps.sum(paid.stream().map(Steps::value).toList()));
        return new Result(
                steps.all(), twice ? Optional.of(GuideNotes.PAPER_TWICE) : Optional.empty());
    }

    /** Also a paper without its premium: else nobody would see that the sum is too low. */
    private static boolean isForThisLine(Paper paper, DocumentFact document) {
        if (!paper.isOf(document)
                || paper.choices().stream()
                        .anyMatch(choice -> choice.match(document) == Match.NO)) {
            return false;
        }
        return switch (paper.field()) {
            case HEALTH ->
                    !paper.values(document).isEmpty() || Paper.values(document, ACCIDENT).isEmpty();
            case ACCIDENT -> !paper.values(document).isEmpty();
            default -> true;
        };
    }

    private static Optional<String> doubt(
            PremiumPersons persons, Paper paper, DocumentFact document, List<ValueFact> values) {
        if (!isDecided(paper, document)) {
            return Optional.of(PremiumTexts.KIND);
        }
        if (!persons.areOfTheReturn(document)) {
            return Optional.of(PremiumTexts.PERSON);
        }
        return values.isEmpty() ? Optional.of(PremiumTexts.AMOUNT) : Optional.empty();
    }

    /** Else the paper stands at two lines, and only one of them may count it. */
    private static boolean isDecided(Paper paper, DocumentFact document) {
        return paper.choices().stream()
                .allMatch(choice ->
                        choice.match(document) == Match.YES
                                && StepCheck.areChecked(choice.values(document)));
    }

    /**
     * Here also two types: a certificate of the year can hold the bill for the accident premium.
     */
    private static boolean isMaybeTwice(List<DocumentFact> papers) {
        return papers.stream()
                .anyMatch(one ->
                        papers.stream()
                                .filter(other -> !other.documentId().equals(one.documentId()))
                                .anyMatch(other ->
                                        SamePaper.isPossible(one, other, "invoice_number")));
    }
}
