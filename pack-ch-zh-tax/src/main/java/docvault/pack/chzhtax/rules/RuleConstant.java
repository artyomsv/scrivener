package docvault.pack.chzhtax.rules;

import docvault.pack.api.ConstantDef;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * An official limit or rate of one tax year, with its source, the place in it and the day on which
 * somebody read it there. T-PAC-09 finds a constant without one of these.
 */
record RuleConstant(
        String id,
        int year,
        Column column,
        BigDecimal value,
        Unit unit,
        String sourceNeedId,
        String sourcePlace,
        LocalDate readOn,
        Status status) {

    /** What the core knows of a constant. */
    ConstantDef definition() {
        return new ConstantDef(id, sourceNeedId, sourcePlace);
    }
}
