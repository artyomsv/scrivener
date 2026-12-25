package docvault.pack.chzhtax.rules;

import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;

/** The person of the form that a line is for. */
enum Who {
    ONE,
    TWO,
    ANY;

    /** The same lines for person 1 and for person 2. */
    static List<LineInputs> each(Function<Who, List<LineInputs>> lines) {
        return Stream.of(ONE, TWO).flatMap(who -> lines.apply(who).stream()).toList();
    }

    /** The codes of person 2 are higher than those of person 1. */
    int code(int first, int step) {
        return this == TWO ? first + step : first;
    }

    /** The short ID of the own entry of this person. */
    String own(String name) {
        return name + (this == TWO ? "_p2" : "_p1");
    }
}
