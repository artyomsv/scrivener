package docvault.pack.chzhtax.rules;

import java.util.List;

/**
 * The rules of one tax year. A later year is a new class, never a question for the year in an old
 * one. A formula that did not change is called from the new class.
 */
interface RuleSet {

    List<RuleConstant> constants();

    /** In the order of the form. */
    List<FormSection> sections();

    /** One for each line that has a rule. */
    List<LineInputs> inputs();

    OpenRules open();

    /** The papers for the canton. */
    List<AttachmentRule> attachments();

    /** In the order of the calculation: a formula uses only the lines above its own. */
    List<Formula> formulas();
}
