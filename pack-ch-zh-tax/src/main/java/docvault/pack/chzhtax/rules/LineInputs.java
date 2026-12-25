package docvault.pack.chzhtax.rules;

import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.Paper.Choice;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

/**
 * What a line of the form is made from (docs/spec/07, section 11), without the calculation. The
 * state of the line comes from here, so a formula cannot forget a value that nobody checked.
 *
 * @param line the section and the code
 * @param papers the values that go to the line
 * @param answers the short IDs of the own entries that the line needs
 * @param entries the short IDs of the own entries that can change the line
 * @param lines the other lines that go to this one, as section and code
 * @param compared other lines that decide about the amount. Alone they do not make it
 * @param types the short IDs of papers that make the line useful, also without a value
 * @param role only a person with this role makes the line useful
 * @param text the own entry whose text is the content of the line
 */
record LineInputs(
        String line,
        Who who,
        List<Paper> papers,
        List<String> answers,
        List<String> entries,
        List<String> lines,
        List<String> compared,
        List<String> types,
        Optional<String> role,
        Optional<String> text) {

    /** What the line with this section and code is made from. */
    static LineInputs of(List<LineInputs> all, String line) {
        return all.stream().filter(inputs -> inputs.line().equals(line)).findFirst().orElseThrow();
    }

    /** Not a paper of the other person. The formula then says what is missing on the paper. */
    boolean hasPaper(YearFacts facts, Household household) {
        return facts.documents().stream()
                .filter(paper ->
                        Fault.is("paper_of_the_other") || household.owns(who, paper) != Match.NO)
                .anyMatch(paper ->
                        types.stream()
                                .anyMatch(type ->
                                        !(type.equals("transport_pass")
                                                        && Fault.is("ticket_always"))
                                                && !(type.equals("childcare_statement")
                                                        && Fault.is("childcare_always"))
                                                && PaperPart.isOf(paper, type)));
    }

    static Builder line(String section, int code) {
        return new Builder(section + "." + code);
    }

    static Builder line(String line) {
        return new Builder(line);
    }

    static final class Builder {

        private final String line;
        private Who who = Who.ANY;
        private final List<Paper> papers = new ArrayList<>();
        private final List<String> answers = new ArrayList<>();
        private final List<String> entries = new ArrayList<>();
        private final List<String> lines = new ArrayList<>();
        private final List<String> compared = new ArrayList<>();
        private final List<String> types = new ArrayList<>();
        private Optional<String> role = Optional.empty();
        private Optional<String> text = Optional.empty();

        private Builder(String line) {
            this.line = line;
        }

        /** The line of one person needs to know who is person 1. */
        Builder person(Who person) {
            who = person;
            return answers("person1");
        }

        Builder paper(String type, String field, Choice... choices) {
            papers.add(new Paper(type, field, List.of(choices)));
            return this;
        }

        Builder answers(String... shortIds) {
            answers.addAll(List.of(shortIds));
            return this;
        }

        /** An answer that alone already makes the line useful. */
        Builder asks(String... shortIds) {
            return answers(shortIds).entries(shortIds);
        }

        Builder entries(String... shortIds) {
            entries.addAll(List.of(shortIds));
            return this;
        }

        Builder lines(String section, int... codes) {
            lines.addAll(places(section, codes));
            return this;
        }

        Builder lines(List<FormLine> formLines) {
            formLines.stream().map(FormLine::place).distinct().forEach(lines::add);
            return this;
        }

        Builder compared(String section, int... codes) {
            compared.addAll(places(section, codes));
            return this;
        }

        /** A line without a code. */
        Builder compared(String place) {
            compared.add(place);
            return this;
        }

        /** A paper of this type is never left out in silence, also if it has no value. */
        Builder always(String... shortTypes) {
            types.addAll(List.of(shortTypes));
            return this;
        }

        Builder role(String word) {
            role = Optional.of(word);
            return this;
        }

        Builder text(String shortId) {
            text = Optional.of(shortId);
            return asks(shortId);
        }

        LineInputs build() {
            return new LineInputs(
                    line,
                    who,
                    List.copyOf(papers),
                    List.copyOf(answers),
                    List.copyOf(entries),
                    List.copyOf(lines),
                    List.copyOf(compared),
                    List.copyOf(types),
                    role,
                    text);
        }

        private static List<String> places(String section, int... codes) {
            return IntStream.of(codes).mapToObj(code -> section + "." + code).toList();
        }
    }
}
