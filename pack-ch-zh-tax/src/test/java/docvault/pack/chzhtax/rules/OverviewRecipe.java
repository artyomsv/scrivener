package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueState;
import docvault.pack.chzhtax.rules.OverviewKind.Shape;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * One made-up combination: what is on one or two papers of one payer.
 *
 * @param counts how often each field of the type is there for a person
 * @param persons the second person has the same fields, or each field once. An amount for the
 *     person of the paper has no name, or has one too
 * @param isEqual each text of a field is the same
 * @param second the second paper, if there is one
 * @param amounts another number gives other amounts
 * @param marked the field that is not checked or not read, or an empty text
 */
record OverviewRecipe(
        OverviewKind kind,
        List<Integer> counts,
        Persons persons,
        boolean isEqual,
        boolean hasRows,
        Optional<Second> second,
        int amounts,
        String marked,
        ValueState state) {

    static final UUID FIRST_CHILD = TestYear.id("TEST-child-1");
    static final UUID SECOND_CHILD = TestYear.id("TEST-child-2");

    private static final int MOST = 3;

    /** Up to here, each count of each field meets each count of all others. */
    private static final int FEW_FIELDS = 3;

    private static final int AMOUNTS = 6;

    /** One of them has a refund above the bill of the second person, but not of both together. */
    private static final List<Integer> SOME_AMOUNTS = List.of(1, 3, 4);

    enum Persons {
        ONE,
        TWO_EQUAL,
        TWO_AND_ONE_IS_COMPLETE,
        TWO_NAMED_EQUAL,
        TWO_NAMED_AND_ONE_IS_COMPLETE;

        private boolean isOneComplete() {
            return this == TWO_AND_ONE_IS_COMPLETE || this == TWO_NAMED_AND_ONE_IS_COMPLETE;
        }

        private boolean areNamed() {
            return this == TWO_NAMED_EQUAL || this == TWO_NAMED_AND_ONE_IS_COMPLETE;
        }

        /** Two children are never the person of the paper here, so both have a name already. */
        private boolean isFor(OverviewKind kind) {
            return !areNamed() || kind.shape() != Shape.CHILD;
        }
    }

    /**
     * The second paper has each field once, each one checked.
     *
     * @param same the words that are equal on both papers. All others are different
     */
    record Second(UUID holder, List<String> same) {

        /** Each choice of equal words, for one person and for two. */
        private static List<Optional<Second>> all(OverviewKind kind) {
            List<Optional<Second>> all = new ArrayList<>();
            all.add(Optional.empty());
            List<String> words = kind.freeWords();
            for (int code = 0; code < 1 << words.size(); code++) {
                List<String> same = new ArrayList<>();
                for (int place = 0; place < words.size(); place++) {
                    if ((code >> place) % 2 == 1) {
                        same.add(words.get(place));
                    }
                }
                all.add(Optional.of(new Second(TestYear.PRIMARY, same)));
                all.add(Optional.of(new Second(TestYear.PARTNER, same)));
            }
            return all;
        }

        private boolean isOfAnother() {
            return holder.equals(TestYear.PARTNER);
        }

        @Override
        public String toString() {
            return (isOfAnother() ? "of another person" : "of the same person")
                    + " with equal "
                    + same;
        }
    }

    static void forEach(OverviewKind kind, Consumer<OverviewRecipe> test) {
        for (List<Integer> counts : counts(kind.fields().size())) {
            for (Persons persons : persons(kind)) {
                for (Optional<Second> second : Second.all(kind)) {
                    if (persons == Persons.ONE || second.stream().noneMatch(Second::isOfAnother)) {
                        forEach(kind, counts, persons, second, test);
                    }
                }
            }
        }
    }

    private static List<Persons> persons(OverviewKind kind) {
        return Stream.of(Persons.values()).filter(persons -> persons.isFor(kind)).toList();
    }

    private static void forEach(
            OverviewKind kind,
            List<Integer> counts,
            Persons persons,
            Optional<Second> second,
            Consumer<OverviewRecipe> test) {
        for (boolean isEqual : List.of(true, false)) {
            // Only a list has rows that mean something. Else they must change nothing.
            boolean canHaveRows = kind.shape() == Shape.LIST || second.isEmpty();
            for (boolean hasRows : canHaveRows ? List.of(false, true) : List.of(false)) {
                OverviewRecipe plain =
                        new OverviewRecipe(
                                kind,
                                counts,
                                persons,
                                isEqual,
                                hasRows,
                                second,
                                /* amounts= */ 1,
                                /* marked= */ "",
                                ValueState.CHECKED);
                SOME_AMOUNTS.forEach(
                        amounts -> test.accept(plain.with(amounts, "", ValueState.CHECKED)));
                // With more than one of them, the paper is open already for two other reasons.
                boolean isAlmostComplete = counts.stream().filter(count -> count != 1).count() <= 1;
                for (String field : isAlmostComplete ? kind.fields() : List.<String>of()) {
                    test.accept(plain.with(SOME_AMOUNTS.getLast(), field, ValueState.MACHINE));
                    test.accept(plain.with(SOME_AMOUNTS.getLast(), field, ValueState.UNCLEAR));
                }
            }
        }
    }

    private OverviewRecipe with(int other, String field, ValueState mark) {
        return new OverviewRecipe(
                kind, counts, persons, isEqual, hasRows, second, other, field, mark);
    }

    /** With many fields, each two of them meet with each count, and the others are there once. */
    private static Set<List<Integer>> counts(int fields) {
        Set<List<Integer>> all = new LinkedHashSet<>();
        if (fields <= FEW_FIELDS) {
            for (int code = 0; code < Math.pow(MOST + 1, fields); code++) {
                List<Integer> counts = new ArrayList<>();
                for (int rest = code; counts.size() < fields; rest /= MOST + 1) {
                    counts.add(rest % (MOST + 1));
                }
                all.add(counts);
            }
            return all;
        }
        for (int pair = 0; pair < fields * fields; pair++) {
            for (int code = 0; code < (MOST + 1) * (MOST + 1); code++) {
                List<Integer> counts = new ArrayList<>(Collections.nCopies(fields, 1));
                counts.set(pair / fields, code / (MOST + 1));
                counts.set(pair % fields, code % (MOST + 1));
                all.add(counts);
            }
        }
        return all;
    }

    /** What is on each paper. */
    List<List<OverviewLine>> papers() {
        List<OverviewLine> first = new ArrayList<>();
        boolean isOne = persons == Persons.ONE;
        addLines(first, counts, 0, isOne ? TestYear.PRIMARY : person(0));
        if (!isOne) {
            addLines(
                    first,
                    persons.isOneComplete() ? Collections.nCopies(counts.size(), 1) : counts,
                    1,
                    person(1));
        }
        return second.map(other -> List.of(first, secondPaper(other)))
                .orElseGet(() -> List.of(first));
    }

    private UUID person(int index) {
        if (kind.shape() == Shape.CHILD) {
            return index == 0 ? FIRST_CHILD : SECOND_CHILD;
        }
        return index == 0 ? TestYear.PRIMARY : TestYear.PARTNER;
    }

    private void addLines(List<OverviewLine> lines, List<Integer> times, int index, UUID person) {
        for (int place = 0; place < times.size(); place++) {
            String field = kind.fields().get(place);
            boolean isAmount = !kind.words().contains(field);
            // Only in a list, a word belongs to a person and not to the paper.
            boolean isThere = isAmount || index == 0 || kind.shape() == Shape.LIST;
            for (int time = 0; isThere && time < times.get(place); time++) {
                int one = MOST * index + time + 1;
                boolean isOfAPerson = isAmount || kind.shape() == Shape.LIST;
                UUID owner = isOfAPerson ? person : TestYear.PRIMARY;
                OverviewLine line =
                        new OverviewLine(
                                owner,
                                !owner.equals(TestYear.PRIMARY)
                                        || (isOfAPerson && persons.areNamed()),
                                hasRows ? one : 0,
                                field,
                                isAmount
                                        ? (amounts + 2 * index + MOST * place + time) % AMOUNTS
                                        : -1,
                                text(field, isEqual ? 1 : one),
                                ValueState.CHECKED);
                lines.add(field.equals(marked) ? line.in(state) : line);
            }
        }
    }

    private List<OverviewLine> secondPaper(Second other) {
        List<OverviewLine> lines = new ArrayList<>();
        for (int place = 0; place < counts.size(); place++) {
            String field = kind.fields().get(place);
            boolean isAmount = !kind.words().contains(field);
            lines.add(
                    new OverviewLine(
                            other.holder(),
                            /* isNamed= */ false,
                            /* row= */ 0,
                            field,
                            isAmount ? Math.floorMod(AMOUNTS - 1 - place, AMOUNTS) : -1,
                            text(field, other.same().contains(field) ? 1 : 9),
                            ValueState.CHECKED));
        }
        return lines;
    }

    private static String text(String field, int number) {
        String word = OverviewKind.DECIDES.get(field);
        if (word != null) {
            return word;
        }
        return field.equals("date") ? "1970-01-0" + number : "TEST-" + number;
    }

    List<DocumentFact> facts(List<List<OverviewLine>> papers) {
        List<DocumentFact> facts = new ArrayList<>();
        facts.add(OverviewLine.paper(1, kind.type(), TestYear.PRIMARY, papers.getFirst()));
        second.ifPresent(other ->
                facts.add(OverviewLine.paper(2, kind.type(), other.holder(), papers.getLast())));
        return facts;
    }

    /** The message of a red test shows the simplest ones first. */
    int size() {
        return counts.stream().mapToInt(count -> count == 1 ? 1 : 2 + count).sum()
                + (persons == Persons.ONE ? 0 : MOST)
                + (second.isEmpty() ? 0 : MOST)
                + (hasRows ? MOST : 0);
    }

    @Override
    public String toString() {
        List<String> parts = new ArrayList<>();
        for (int place = 0; place < counts.size(); place++) {
            parts.add(kind.fields().get(place) + " x" + counts.get(place));
        }
        parts.add("persons " + persons);
        parts.add(isEqual ? "equal texts" : "different texts");
        parts.add(hasRows ? "rows" : "no rows");
        parts.add("second paper " + second.map(Second::toString).orElse("NONE"));
        parts.add("amounts " + amounts);
        parts.add(marked.isEmpty() ? "all checked" : marked + " " + state);
        return String.join(", ", parts);
    }
}
