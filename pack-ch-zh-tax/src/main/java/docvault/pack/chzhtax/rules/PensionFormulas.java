package docvault.pack.chzhtax.rules;

import java.util.ArrayList;
import java.util.List;

/** The rules C14, C15 and C19 of docs/spec/07, section 11. */
final class PensionFormulas {

    static final String LINE = "ch-zh-tax.line.deductions.";

    /** It says what earned income is, and how the 20% and a purchase are counted. */
    static final String CIRCULAR_18A = "ch-zh-tax.src.estv_circular_18a";

    /** Article 7a has the conditions of a purchase. */
    static final String BVV_3 = "ch-zh-tax.src.ch_bvv3";

    private PensionFormulas() {}

    static List<Formula> of(List<RuleConstant> year) {
        PensionConstants constants = PensionConstants.of(year);
        List<Formula> all = new ArrayList<>();
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            all.add(new PaidFormula(LINE + who.code(262, 1), who, "paid_ordinary"));
            all.add(new PaidFormula(LINE + who.code(276, 2), who, "paid_purchase"));
        }
        for (String column : List.of(".state", ".federal")) {
            all.add(new Pillar3aFormula(LINE + 260 + column, Who.ONE, constants));
            all.add(new Pillar3aFormula(LINE + 261 + column, Who.TWO, constants));
            all.add(new Pillar3aPurchaseFormula(LINE + 264 + column, constants));
            all.add(new FundPurchaseFormula(LINE + 280 + column));
        }
        return List.copyOf(all);
    }
}
