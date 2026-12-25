package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Money;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Made-up bills for the rule C20, and what its tests ask. All constants are confirmed. */
final class EducationPapers {

    static final List<UUID> ADULTS = List.of(TestYear.PRIMARY, TestYear.PARTNER);

    static final List<String> COLUMNS = List.of(".state", ".federal");

    /** The rules of 2026, as if somebody had confirmed each constant. */
    private record Confirmed(Rules2026 real) implements RuleSet {

        @Override
        public List<RuleConstant> constants() {
            return real.constants().stream().map(Confirmed::confirmed).toList();
        }

        private static RuleConstant confirmed(RuleConstant known) {
            return new RuleConstant(
                    known.id(),
                    known.year(),
                    known.column(),
                    known.value(),
                    known.unit(),
                    known.sourceNeedId(),
                    known.sourcePlace(),
                    known.readOn(),
                    Status.CONFIRMED);
        }

        @Override
        public List<FormSection> sections() {
            return real.sections();
        }

        @Override
        public List<LineInputs> inputs() {
            return real.inputs();
        }

        @Override
        public List<AttachmentRule> attachments() {
            return real.attachments();
        }

        @Override
        public OpenRules open() {
            return real.open();
        }

        @Override
        public List<Formula> formulas() {
            return real.formulas();
        }
    }

    static final RuleSet CONFIRMED = new Confirmed(new Rules2026());

    private EducationPapers() {}

    static TestYear answered() {
        return TestYear.couple()
                .says("education_allowed_p1", "YES")
                .says("education_allowed_p2", "YES");
    }

    static TestYear year(int person, String costs, String others) {
        return answered()
                .document(
                        new TestPaper("1", "education_cost", ADULTS.get(person))
                                .francs("amount", costs)
                                .francs("paid_by_others", others)
                                .build());
    }

    /** Nobody else paid. The costs are still missing. */
    static TestPaper paper(String name, UUID person) {
        return new TestPaper(name, "education_cost", person).francs("paid_by_others", "0.00");
    }

    static BigDecimal limit(String column) {
        return Constants2026.ALL.stream()
                .filter(known -> known.id().equals("ch-zh-tax.2026.education_limit" + column))
                .findFirst()
                .orElseThrow()
                .value();
    }

    static String text(BigDecimal limit, String more) {
        return limit.add(new BigDecimal(more)).toPlainString();
    }

    static String total(String column) {
        return "deductions.292" + column;
    }

    static void assertReady(BigDecimal francs, GuideField line) {
        assertEquals(GuideFieldState.READY, line.state(), line.id());
        assertEquals(francs(francs), line.amount(), line.id());
    }

    static void assertOpen(GuideField line) {
        assertEquals(GuideFieldState.NEEDS_CHECK, line.state(), line.id());
        assertEquals(Optional.empty(), line.amount(), line.id());
    }

    static Optional<Money> francs(BigDecimal amount) {
        return Optional.of(new Money(amount, "CHF"));
    }

    static Map<String, GuideField> guide(TestYear year) {
        return TestRules.guide(CONFIRMED, year.facts(), year.entries());
    }
}
