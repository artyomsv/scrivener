package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.ConstantDef;
import docvault.pack.api.YearSupport;
import docvault.pack.chzhtax.ZurichTaxPack;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T-PAC-09: each constant of a rule set has a source, a place, a read date and its own ID. */
@Covers({"FR-52", "FR-80"})
class RuleSetsTest {

    private static final int TEST_YEAR = 1970;

    private static final String ID = "ch-zh-tax.1970.test";

    private static final String SOURCE = "TEST-source";

    private static final String PLACE = "TEST-place";

    private static final LocalDate DAY = LocalDate.EPOCH;

    private static final BigDecimal VALUE = new BigDecimal("0.01");

    /** A made-up year. Its name is the one that a rule set of this year must have. */
    private record Rules1970(List<RuleConstant> constants) implements RuleSet {

        @Override
        public List<FormSection> sections() {
            return List.of();
        }

        @Override
        public List<LineInputs> inputs() {
            return List.of();
        }

        @Override
        public OpenRules open() {
            return new OpenRules(List.of(), Map.of(), Set.of());
        }

        @Override
        public List<AttachmentRule> attachments() {
            return List.of();
        }

        @Override
        public List<Formula> formulas() {
            return List.of();
        }
    }

    @Test
    void theConstantsHaveNoFault() {
        List<String> faults =
                RuleSets.BY_YEAR.entrySet().stream()
                        .flatMap(entry ->
                                ConstantFaults.of(entry.getKey(), entry.getValue()).stream())
                        .toList();

        assertEquals(List.of(), faults);
    }

    @Test
    void goodConstantsHaveNoFault() {
        List<RuleConstant> good =
                List.of(
                        constant(ID, Column.BOTH),
                        constant(ID + "_2.state", Column.STATE),
                        constant(ID + "_2.federal", Column.FEDERAL),
                        constant(ID + "_3", Column.STATE));

        assertEquals(List.of(), ConstantFaults.of(TEST_YEAR, new Rules1970(good)));
    }

    /** The planted faults: without them, a rule set without constants would prove nothing. */
    @ParameterizedTest
    @MethodSource("brokenConstants")
    void aBrokenConstantIsFound(String fault, RuleConstant broken) {
        assertEquals(
                List.of(broken.id() + ": " + fault),
                ConstantFaults.of(TEST_YEAR, new Rules1970(List.of(broken))));
    }

    static Stream<Arguments> brokenConstants() {
        String id = "wrong ID for its year and column";
        String value = "no value, unit or status";
        return Stream.of(
                Arguments.of("no source", constant(null, PLACE, DAY)),
                Arguments.of("no source", constant(" ", PLACE, DAY)),
                Arguments.of("no place", constant(SOURCE, null, DAY)),
                Arguments.of("no place", constant(SOURCE, "", DAY)),
                Arguments.of("no read date", constant(SOURCE, PLACE, null)),
                Arguments.of(value, constant(null, Unit.CHF, Status.PRELIMINARY)),
                Arguments.of(value, constant(VALUE, null, Status.PRELIMINARY)),
                Arguments.of(value, constant(VALUE, Unit.CHF, null)),
                Arguments.of("another year", constantOf(TEST_YEAR + 1)),
                Arguments.of(id, constant(null, Column.BOTH)),
                Arguments.of(id, constant(ID, null)),
                Arguments.of(id, constant("ch-zh-tax.1971.test", Column.BOTH)),
                Arguments.of(id, constant("TEST-pack.1970.test", Column.BOTH)),
                Arguments.of(id, constant(ID + ".state", Column.BOTH)),
                Arguments.of(id, constant(ID + ".state", Column.FEDERAL)),
                Arguments.of(id, constant(ID + ".federal", Column.STATE)));
    }

    @Test
    void anIdThatIsThereTwiceIsFound() {
        List<RuleConstant> twice =
                List.of(constant(ID, Column.STATE), constant(ID, Column.FEDERAL));

        assertEquals(
                List.of(ID + ": there twice"), ConstantFaults.of(TEST_YEAR, new Rules1970(twice)));
    }

    @Test
    void theClassOfAnotherYearIsFound() {
        assertEquals(
                List.of("Rules1970: not the class of 1971"),
                ConstantFaults.of(TEST_YEAR + 1, new Rules1970(List.of())));
    }

    @Test
    void theYear2026HasItsRuleSet() {
        assertInstanceOf(Rules2026.class, RuleSets.of(2026).orElseThrow());
        assertTrue(RuleSets.exists(2026));
    }

    @ParameterizedTest
    @ValueSource(ints = {2025, 2027})
    void anotherYearHasNone(int year) {
        assertTrue(RuleSets.of(year).isEmpty());
        assertFalse(RuleSets.exists(year));
        assertEquals(List.of(), RuleSets.constants(year));
    }

    /** Else the user could start a return that nobody can calculate. */
    @Test
    void onlyAYearWithARuleSetHasAReturn() {
        ZurichTaxPack pack = new ZurichTaxPack();
        List<Integer> years =
                IntStream.rangeClosed(1900, 2100)
                        .filter(year -> pack.yearSupport(year) == YearSupport.FULL)
                        .boxed()
                        .toList();

        assertEquals(RuleSets.BY_YEAR.keySet().stream().sorted().toList(), years);
    }

    @Test
    void theCoreGetsTheSourceAndThePlace() {
        assertEquals(new ConstantDef(ID, SOURCE, PLACE), constant(ID, Column.BOTH).definition());
    }

    private static RuleConstant constant(String id, Column column) {
        return new RuleConstant(
                id, TEST_YEAR, column, VALUE, Unit.CHF, SOURCE, PLACE, DAY, Status.PRELIMINARY);
    }

    private static RuleConstant constant(String source, String place, LocalDate readOn) {
        return new RuleConstant(
                ID,
                TEST_YEAR,
                Column.BOTH,
                VALUE,
                Unit.CHF,
                source,
                place,
                readOn,
                Status.PRELIMINARY);
    }

    private static RuleConstant constant(BigDecimal value, Unit unit, Status status) {
        return new RuleConstant(
                ID, TEST_YEAR, Column.BOTH, value, unit, SOURCE, PLACE, DAY, status);
    }

    private static RuleConstant constantOf(int year) {
        return new RuleConstant(
                ID, year, Column.BOTH, VALUE, Unit.CHF, SOURCE, PLACE, DAY, Status.PRELIMINARY);
    }
}
