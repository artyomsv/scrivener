package docvault.pack.chzhtax.rules;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Finds the constants of a rule set that break docs/spec/07, section 3.3. */
final class ConstantFaults {

    private static final String WORDS = "[a-z0-9]+(?:_[a-z0-9]+)*";

    private ConstantFaults() {}

    static List<String> of(int year, RuleSet rules) {
        List<String> faults = new ArrayList<>();
        String name = rules.getClass().getSimpleName();
        if (!name.equals("Rules" + year)) {
            faults.add(name + ": not the class of " + year);
        }
        Set<String> seen = new HashSet<>();
        for (RuleConstant constant : rules.constants()) {
            if (!seen.add(constant.id())) {
                faults.add(constant.id() + ": there twice");
            }
            of(year, constant).forEach(fault -> faults.add(constant.id() + ": " + fault));
        }
        return faults;
    }

    private static List<String> of(int year, RuleConstant constant) {
        List<String> faults = new ArrayList<>();
        if (isEmpty(constant.sourceNeedId())) {
            faults.add("no source");
        }
        if (isEmpty(constant.sourcePlace())) {
            faults.add("no place");
        }
        if (constant.readOn() == null) {
            faults.add("no read date");
        }
        if (constant.value() == null || constant.unit() == null || constant.status() == null) {
            faults.add("no value, unit or status");
        }
        if (constant.year() != year) {
            faults.add("another year");
        }
        if (!hasIdOf(year, constant)) {
            faults.add("wrong ID for its year and column");
        }
        return faults;
    }

    /**
     * A constant of one column may do without the ending, if the other column has no such value.
     */
    private static boolean hasIdOf(int year, RuleConstant constant) {
        if (constant.id() == null || constant.column() == null) {
            return false;
        }
        String ending =
                switch (constant.column()) {
                    case STATE -> "(?:\\.state)?";
                    case FEDERAL -> "(?:\\.federal)?";
                    case BOTH -> "";
                };
        String start = Pattern.quote("ch-zh-tax." + year + ".");
        return constant.id().matches(start + WORDS + ending);
    }

    private static boolean isEmpty(String text) {
        return text == null || text.isBlank();
    }
}
