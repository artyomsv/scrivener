package docvault.pack.chzhtax.rules;

import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.GuideSection;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.Formula.Result;
import docvault.pack.chzhtax.rules.LineState.Content;
import docvault.pack.chzhtax.rules.LineState.Reason;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Makes the guide of one return. An instance is for one answer. */
final class GuideBuilder {

    private static final Set<GuideFieldState> SETTLED =
            Set.of(GuideFieldState.READY, GuideFieldState.EMPTY);

    private final RuleSet rules;
    private final YearFacts facts;
    private final List<OwnEntry> entries;
    private final OwnAnswers answers;
    private final Household household;
    private final StepCheck stepCheck;
    private final Map<String, LineInputs> inputs;
    private final Map<String, Formula> formulas;
    private final Map<String, List<FormLine>> linesByPlace;
    private final Map<String, List<ValueFact>> openLines;
    private final List<ListEntry> listEntries;

    /** A line needs other lines, and some of them stand below it on the form. */
    private final Map<String, GuideField> done = new HashMap<>();

    GuideBuilder(RuleSet rules, YearFacts unsorted, List<OwnEntry> unsortedEntries) {
        this.rules = rules;
        this.facts = SortedFacts.of(unsorted);
        this.entries = SortedFacts.of(unsortedEntries);
        List<UUID> adults = Household.adults(facts);
        this.answers = new OwnAnswers(entries, adults);
        this.household = new Household(adults, answers.person1());
        this.stepCheck = new StepCheck(facts, rules.constants(), answers);
        this.inputs = byKey(rules.inputs(), LineInputs::line);
        this.formulas = byKey(rules.formulas(), Formula::lineId);
        this.linesByPlace =
                rules.sections().stream()
                        .flatMap(section -> section.all().stream())
                        .collect(Collectors.groupingBy(FormLine::place));
        this.openLines = OpenTopic.lines(rules.open().topics(), facts, household);
        this.listEntries = rules.listEntries(facts);
        listEntries.forEach(entry -> done.put(entry.field().id(), entry.field()));
    }

    private static <T> Map<String, T> byKey(List<T> all, Function<T, String> key) {
        return all.stream().collect(Collectors.toMap(key, Function.identity()));
    }

    List<GuideSection> sections() {
        boolean partYear = answers.says("full_year_zurich", "NO");
        return rules.sections().stream()
                .map(section ->
                        new GuideSection(
                                section.id(),
                                section.id(),
                                section.originalName(),
                                section.all().stream()
                                        .flatMap(line -> shown(line, partYear))
                                        .toList()))
                .toList();
    }

    /** A list of the form stands before its total. */
    private Stream<GuideField> shown(FormLine line, boolean partYear) {
        Stream<GuideField> all =
                Stream.concat(
                        listEntries.stream()
                                .filter(entry -> entry.column().standsBefore(line))
                                .map(ListEntry::field),
                        Stream.of(line).filter(this::isShown).map(this::field));
        return partYear ? all.map(field -> FieldWriter.partYear(line, field)) : all;
    }

    /** A line without a rule is only there if something points to it. */
    private boolean isShown(FormLine line) {
        return line.kind() != FormLine.Kind.OPEN || field(line).state() != GuideFieldState.EMPTY;
    }

    private GuideField field(FormLine line) {
        GuideField known = done.get(line.id());
        if (known == null) {
            known = isOpen(line) ? openField(line) : supportedField(line);
            done.put(line.id(), known);
        }
        return known;
    }

    /** docs/spec/07, 4.2: with shared custody the pack has no rule for the children. */
    private boolean isOpen(FormLine line) {
        return line.kind() == FormLine.Kind.OPEN
                || (answers.says("shared_custody", "YES")
                        && rules.open().withSharedCustody().contains(line.place()));
    }

    private GuideField openField(FormLine line) {
        List<ValueFact> values =
                line.kind() == FormLine.Kind.OPEN
                        ? openLines.getOrDefault(line.place(), List.of())
                        : PaperValues.of(inputs.get(line.place()), facts, household).values();
        Optional<Money> own = answers.amount(OwnForms.lineEntry(line));
        GuideFieldState state = GuideFieldState.NOT_SUPPORTED;
        if (own.isPresent()) {
            state =
                    StepCheck.areChecked(values)
                            ? GuideFieldState.READY
                            : GuideFieldState.NEEDS_CHECK;
        } else if (!isPointedAt(line)) {
            state = GuideFieldState.EMPTY;
        }
        return FieldWriter.field(
                line,
                state,
                own,
                List.of(),
                values,
                List.of(),
                own.map(amount -> GuideNotes.OWN_ENTRY_ONLY));
    }

    private boolean isPointedAt(FormLine line) {
        if (line.kind() != FormLine.Kind.OPEN || openLines.containsKey(line.place())) {
            return true;
        }
        return rules.open().byCount().entrySet().stream()
                .filter(entry -> entry.getValue().equals(line.place()))
                .anyMatch(entry ->
                        answers.isGiven(entry.getKey()) && !answers.says(entry.getKey(), "0"));
    }

    private GuideField supportedField(FormLine line) {
        LineInputs input = inputs.get(line.place());
        PaperValues papers = PaperValues.of(input, facts, household);
        Optional<Money> own = answers.amount(OwnForms.lineEntry(line));
        List<GuideField> sources = sources(line, input);
        Set<Reason> reasons = EnumSet.noneOf(Reason.class);
        Optional<Result> result = Optional.empty();
        Content content = Content.NOTHING;
        boolean useful = isUseful(input, papers, sources);
        if (useful || own.isPresent()) {
            List<GuideField> others =
                    Stream.concat(
                                    sources.stream(),
                                    fields(input.compared(), line.column()).stream())
                            .toList();
            addReasons(reasons, input, papers, others);
            if (useful) {
                result =
                        Optional.ofNullable(formulas.get(line.id()))
                                .map(formula ->
                                        missingPart(formula, others)
                                                .orElseGet(() ->
                                                        formula.result(
                                                                facts, entries, amounts(others))));
                content = content(input, result);
                result.ifPresent(found -> reasons.addAll(stepCheck.reasons(found, done)));
            }
        }
        List<ValueFact> values = stepCheck.values(papers.values(), result);
        return FieldWriter.field(
                line,
                LineState.of(own.isPresent() ? Content.RESULT : content, reasons),
                own,
                result.map(Result::steps).orElse(List.of()),
                values,
                stepCheck.sources(Optional.ofNullable(formulas.get(line.id())), result),
                note(own.isPresent(), content, reasons, result),
                input.text().flatMap(answers::text));
    }

    private List<GuideField> sources(FormLine line, LineInputs input) {
        Stream<GuideField> list =
                listEntries.stream()
                        .filter(entry -> entry.column().goesTo(line))
                        .map(ListEntry::field);
        return Stream.concat(list, fields(input.lines(), line.column()).stream()).toList();
    }

    /** Without a result. The note of the other line says why, if it has one. */
    private Optional<Result> missingPart(Formula formula, List<GuideField> others) {
        Set<String> parts = formula.parts(facts);
        return others.stream()
                .filter(field -> parts.contains(field.id()))
                .filter(field -> field.amount().isEmpty() && !SETTLED.contains(field.state()))
                .findFirst()
                .map(field ->
                        field.noteKey()
                                .orElse(
                                        Fault.is("part_note")
                                                ? GuideNotes.ANSWER_MISSING
                                                : GuideNotes.PART_MISSING))
                .map(note -> new Result(List.of(), Optional.empty(), Optional.of(note)));
    }

    private boolean isUseful(LineInputs input, PaperValues papers, List<GuideField> sources) {
        if (input.entries().stream().anyMatch(answers::isGiven)) {
            return true;
        }
        boolean hasRole =
                input.role().isEmpty()
                        || facts.persons().stream()
                                .anyMatch(person -> person.role().equals(input.role().get()));
        boolean onlyRole =
                input.role().isPresent() && input.papers().isEmpty() && input.lines().isEmpty();
        return hasRole
                && (onlyRole
                        || !papers.values().isEmpty()
                        || papers.open()
                        || input.hasPaper(facts, household)
                        || sources.stream()
                                .anyMatch(field -> field.state() != GuideFieldState.EMPTY));
    }

    private Content content(LineInputs input, Optional<Result> result) {
        if (input.text().flatMap(answers::text).isPresent()) {
            return Content.RESULT;
        }
        return result.map(found -> found.steps().isEmpty() ? Content.NO_RESULT : Content.RESULT)
                .orElse(Content.NOT_CALCULATED);
    }

    private void addReasons(
            Set<Reason> reasons, LineInputs input, PaperValues papers, List<GuideField> others) {
        if (!StepCheck.areChecked(papers.values())) {
            reasons.add(Reason.VALUE_NOT_CHECKED);
        }
        boolean unread =
                input.entries().stream()
                        .anyMatch(entry -> answers.isGiven(entry) && !answers.isAnswered(entry));
        if (papers.open() || unread || !input.answers().stream().allMatch(answers::isAnswered)) {
            reasons.add(Reason.ANSWER_MISSING);
        }
        if (!others.stream().allMatch(field -> SETTLED.contains(field.state()))) {
            reasons.add(Reason.LINE_NOT_READY);
        }
    }

    private static Optional<String> note(
            boolean own, Content content, Set<Reason> reasons, Optional<Result> result) {
        if (own) {
            return Optional.of(
                    content == Content.RESULT
                            ? GuideNotes.OWN_ENTRY_USED
                            : GuideNotes.OWN_ENTRY_ONLY);
        }
        Optional<String> doubt = result.flatMap(Result::doubt);
        // No answer helps if the paper is of a person outside the return.
        boolean missing =
                reasons.contains(Reason.ANSWER_MISSING)
                        && (Fault.is("foreign_note")
                                || !doubt.equals(Optional.of(AssetTexts.OTHER_OWNER)));
        return missing
                ? Optional.of(GuideNotes.ANSWER_MISSING)
                : doubt.or(() -> result.flatMap(Result::note));
    }

    /** The fields of other lines. The state tax never uses an amount of the federal tax. */
    private List<GuideField> fields(List<String> places, Column column) {
        return places.stream()
                .flatMap(place -> linesByPlace.get(place).stream())
                .filter(line ->
                        line.column() == column
                                || line.column() == Column.BOTH
                                || column == Column.BOTH)
                .map(this::field)
                .toList();
    }

    private static Map<String, Money> amounts(List<GuideField> fields) {
        Map<String, Money> amounts = new TreeMap<>();
        fields.forEach(
                field -> field.amount().ifPresent(amount -> amounts.put(field.id(), amount)));
        return amounts;
    }
}
