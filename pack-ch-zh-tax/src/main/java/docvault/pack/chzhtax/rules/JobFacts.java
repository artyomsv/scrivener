package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** What the papers and the own entries say about the main job of one person. */
// holds content
record JobFacts(Who who, YearFacts facts, OwnAnswers answers, Household household) {

    private static final String SALARY = "salary_certificate";

    static JobFacts of(Who who, YearFacts facts, List<OwnEntry> entries) {
        OwnAnswers answers = new OwnAnswers(entries, Household.adults(facts));
        return new JobFacts(
                who, facts, answers, new Household(Household.adults(facts), answers.person1()));
    }

    boolean isGiven(String name) {
        return answers.isGiven(who.own(name));
    }

    Optional<String> text(String name) {
        return answers.text(who.own(name));
    }

    Optional<Money> amount(String name) {
        return answers.amount(who.own(name));
    }

    Optional<BigDecimal> number(String name) {
        return text(name).map(BigDecimal::new);
    }

    /** An entry that nobody can read. It is another case than no entry. */
    boolean isUnreadable(String name) {
        return isGiven(name) && !answers.isAnswered(who.own(name));
    }

    /** Also a paper of which nobody knows whose it is, and a paper without a value. */
    List<DocumentFact> papers(String type) {
        return facts.documents().stream()
                .filter(document -> document.documentTypeId().equals("ch-zh-tax." + type))
                .filter(document ->
                        household.owns(who, document) != Match.NO
                                || document.values().stream()
                                        .anyMatch(value ->
                                                household.owns(who, document, value) != Match.NO))
                .toList();
    }

    /** Also a value of which nobody knows whose it is: the line then needs a look. */
    List<ValueFact> values(String type, String field) {
        Paper paper = new Paper(type, field, List.of());
        List<ValueFact> values = new ArrayList<>();
        for (DocumentFact document : facts.documents()) {
            if (paper.isOf(document)) {
                paper.values(document).stream()
                        .filter(value -> household.owns(who, document, value) != Match.NO)
                        .forEach(values::add);
            }
        }
        return List.copyOf(values);
    }

    /**
     * A box of the salary certificates. That of a side job does not count: its costs have their own
     * line.
     */
    Box box(String field) {
        Paper paper = new Paper(SALARY, field, List.of());
        int certificates = 0;
        int crosses = 0;
        boolean read = true;
        List<ValueFact> values = new ArrayList<>();
        for (DocumentFact document : facts.documents()) {
            List<ValueFact> found = paper.isOf(document) ? paper.values(document) : List.of();
            if (!paper.isOf(document) || jobOf(document, found) == Match.NO) {
                continue;
            }
            certificates++;
            crosses += found.stream().anyMatch(value -> value.text().equals("true")) ? 1 : 0;
            read &= jobOf(document, found) == Match.YES && isAnswer(found);
            values.addAll(found);
        }
        boolean mixed = crosses > 0 && crosses < certificates;
        return new Box(
                crosses > 0 && !mixed,
                mixed,
                certificates > 0 && read && !mixed,
                List.copyOf(values));
    }

    /** Whether a checked certificate says that this person has a main job. */
    boolean hasMainJob() {
        Paper paper = new Paper(SALARY, "side_job", List.of());
        return facts.documents().stream()
                .filter(paper::isOf)
                .anyMatch(document -> jobOf(document, paper.values(document)) == Match.YES);
    }

    /** Only a clear NO is an answer that needs no look. */
    boolean isFullTime() {
        String name =
                (Fault.is("other_person") ? (who == Who.ONE ? Who.TWO : Who.ONE) : who)
                        .own("part_time");
        return (answers.says(name, "NO") && !Fault.is("no_is_open"))
                || (Fault.is("yes_counts") && answers.says(name, "YES"))
                || (Fault.is("open_counts") && !answers.isGiven(name))
                || (Fault.is("unreadable_counts")
                        && answers.isGiven(name)
                        && !answers.isAnswered(name));
    }

    /**
     * Whether each certificate of a main job is for the whole year. Only a checked date says so.
     */
    boolean isWholeYear() {
        Paper salary = new Paper(SALARY, "net_salary", List.of());
        List<DocumentFact> papers =
                facts.documents().stream()
                        .filter(salary::isOf)
                        .filter(document -> jobOf(document, salary.values(document)) != Match.NO)
                        .toList();
        return (Fault.is("no_certificate") || !papers.isEmpty())
                && papers.stream()
                        .allMatch(document ->
                                isDate(document, "period_from", facts.year() + "-01-01")
                                        && isDate(document, "period_to", facts.year() + "-12-31"));
    }

    private static boolean isDate(DocumentFact document, String field, String date) {
        List<ValueFact> values = Paper.values(document, field);
        return values.size() == 1
                && (Fault.is("date_unchecked") || StepCheck.areChecked(values))
                && values.getFirst().text().equals(date);
    }

    /** OPEN also if nobody checked the word: a wrong one would choose the wrong job. */
    private Match jobOf(DocumentFact document, List<ValueFact> values) {
        Match owner =
                values.size() == 1
                        ? household.owns(who, document, values.getFirst())
                        : household.owns(who, document);
        Match mainJob = Inputs2026.MAIN_JOB.match(document);
        if (owner == Match.NO || mainJob == Match.NO) {
            return Match.NO;
        }
        boolean sure =
                owner == Match.YES
                        && mainJob == Match.YES
                        && StepCheck.areChecked(Inputs2026.MAIN_JOB.values(document));
        return sure ? Match.YES : Match.OPEN;
    }

    private static boolean isAnswer(List<ValueFact> values) {
        return values.size() == 1
                && StepCheck.areChecked(values)
                && List.of("true", "false").contains(values.getFirst().text());
    }

    @Override
    public String toString() {
        return "JobFacts[]";
    }

    /**
     * The same box of all certificates.
     *
     * @param crossed all of them have the cross
     * @param mixed only some of them have it, so nobody can say for which days it counts
     * @param sure a person checked the box in each certificate, and there is at least one
     */
    // holds content
    record Box(boolean crossed, boolean mixed, boolean sure, List<ValueFact> values) {

        Optional<String> doubt() {
            return sure ? Optional.empty() : Optional.of(GuideNotes.CERTIFICATE_UNCLEAR);
        }

        @Override
        public String toString() {
            return "Box[values " + values.size() + "]";
        }
    }
}
