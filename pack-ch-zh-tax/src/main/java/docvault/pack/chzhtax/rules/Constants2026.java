package docvault.pack.chzhtax.rules;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * The limits and rates of docs/spec/07, section 12. Each one was read in the paper that it names.
 * The guide is the part-year edition, so no number is confirmed before the full-year guide.
 */
final class Constants2026 {

    private static final LocalDate READ_ON = LocalDate.of(2026, 12, 25);

    private static final String GUIDE = "zh_guide_2026_part";
    private static final String FORM_340 = "zh_form_340_2026";
    private static final String FORM_360 = "zh_form_360_2026";
    private static final String FORM_365 = "zh_form_365_2026";
    private static final String FORM_367 = "zh_form_367_2026";

    private static final String TRAVEL = "S. 12, Berufsauslagen, Ziffer 1";
    private static final String MEALS = "S. 12, Berufsauslagen, Ziffer 2.1";
    private static final String SHIFT = "S. 12, Berufsauslagen, Ziffer 2.2";
    private static final String JOB = "S. 13, Berufsauslagen, Ziffer 3";
    private static final String SIDE_JOB = "S. 13, Berufsauslagen, Ziffer 5";
    private static final String PILLAR_3A = "S. 14, Beiträge an die 3. Säule a, Ziffer 14";
    private static final String COUPLE = "Teil B, Ziffer 1, Code 611";
    private static final String SINGLE = "Teil B, Ziffer 2, Code 612";
    private static final String EDUCATION = "Zulässiger Abzug, Codes 2920 und 2921";
    private static final String ASSET_COSTS = "S. 16, Pauschale zu Ziffer 16.3";
    private static final String PARTIES = "S. 16, Beiträge an politische Parteien, Ziffer 16.5";
    private static final String CHILDCARE = "S. 17, Abzug für fremdbetreute Kinder, Ziffer 16.6";
    private static final String TWO_EARNERS = "S. 17, Sonderabzug, Ziffer 17";
    private static final String DONATIONS = "S. 18, Gemeinnützige Zuwendungen, Ziffer 22.2";
    private static final String CHILDREN = "S. 19, Kinderabzug, Ziffer 24.1";

    /** In the order of the specification. */
    static final List<RuleConstant> ALL =
            List.of(
                    state("travel_limit", "5200", Unit.CHF, GUIDE, TRAVEL),
                    federal("travel_limit", "3300", Unit.CHF, GUIDE, TRAVEL),
                    both("travel_bicycle", "700", Unit.CHF, GUIDE, TRAVEL),
                    both("travel_car_km", "0.75", Unit.CHF_PER_KM, GUIDE, TRAVEL),
                    both("travel_motorcycle_km", "0.40", Unit.CHF_PER_KM, GUIDE, TRAVEL),
                    both("travel_days_usual", "240", Unit.DAYS, FORM_360, "Ziffer 1.3"),
                    both("meal_day_full", "15", Unit.CHF_PER_DAY, GUIDE, MEALS),
                    both("meal_year_full", "3200", Unit.CHF, GUIDE, MEALS),
                    both("meal_day_reduced", "7.50", Unit.CHF_PER_DAY, GUIDE, MEALS),
                    both("meal_year_reduced", "1600", Unit.CHF, GUIDE, MEALS),
                    both("shift_day", "15", Unit.CHF_PER_DAY, GUIDE, SHIFT),
                    both("shift_year", "3200", Unit.CHF, GUIDE, SHIFT),
                    both("job_costs_rate", "3", Unit.PERCENT, GUIDE, JOB),
                    both("job_costs_min", "2000", Unit.CHF, GUIDE, JOB),
                    both("job_costs_max", "4000", Unit.CHF, GUIDE, JOB),
                    both("side_job_rate", "20", Unit.PERCENT, GUIDE, SIDE_JOB),
                    both("side_job_min", "800", Unit.CHF, GUIDE, SIDE_JOB),
                    both("side_job_max", "2400", Unit.CHF, GUIDE, SIDE_JOB),
                    both("pillar3a_small", "7258", Unit.CHF, GUIDE, PILLAR_3A),
                    both("pillar3a_rate", "20", Unit.PERCENT, GUIDE, PILLAR_3A),
                    both("pillar3a_large", "36288", Unit.CHF, GUIDE, PILLAR_3A),
                    both("pillar3a_purchase", "7258", Unit.CHF, GUIDE, PILLAR_3A),
                    state("premium_couple", "5800", Unit.CHF, FORM_365, COUPLE),
                    federal("premium_couple", "3700", Unit.CHF, FORM_365, COUPLE),
                    state("premium_couple_no_pension", "8700", Unit.CHF, FORM_365, COUPLE),
                    federal("premium_couple_no_pension", "5550", Unit.CHF, FORM_365, COUPLE),
                    state("premium_single", "2900", Unit.CHF, FORM_365, SINGLE),
                    federal("premium_single", "1800", Unit.CHF, FORM_365, SINGLE),
                    state("premium_single_no_pension", "4350", Unit.CHF, FORM_365, SINGLE),
                    federal("premium_single_no_pension", "2700", Unit.CHF, FORM_365, SINGLE),
                    state("premium_child", "1300", Unit.CHF, FORM_365, "Teil B, Code 613"),
                    federal("premium_child", "700", Unit.CHF, FORM_365, "Teil B, Code 613"),
                    state("premium_supported", "1300", Unit.CHF, FORM_365, "Teil B, Code 614"),
                    federal("premium_supported", "700", Unit.CHF, FORM_365, "Teil B, Code 615"),
                    state("education_limit", "12600", Unit.CHF, FORM_367, EDUCATION),
                    federal("education_limit", "13000", Unit.CHF, FORM_367, EDUCATION),
                    both("asset_cost_rate", "3", Unit.PER_MILLE, GUIDE, ASSET_COSTS),
                    both("asset_cost_limit", "6000", Unit.CHF, GUIDE, ASSET_COSTS),
                    state("party_couple", "21000", Unit.CHF, GUIDE, PARTIES),
                    federal("party_couple", "10600", Unit.CHF, GUIDE, PARTIES),
                    state("party_single", "10500", Unit.CHF, GUIDE, PARTIES),
                    federal("party_single", "10600", Unit.CHF, GUIDE, PARTIES),
                    state("childcare_limit", "25300", Unit.CHF, GUIDE, CHILDCARE),
                    federal("childcare_limit", "25800", Unit.CHF, GUIDE, CHILDCARE),
                    both("childcare_age", "14", Unit.YEARS, GUIDE, CHILDCARE),
                    state("childcare_flat_part", "20", Unit.PERCENT, "zstb_34_1", "Rz 44"),
                    federal("two_earners_rate", "50", Unit.PERCENT, GUIDE, TWO_EARNERS),
                    federal("two_earners_min", "8600", Unit.CHF, GUIDE, TWO_EARNERS),
                    state("two_earners_max", "6200", Unit.CHF, GUIDE, TWO_EARNERS),
                    federal("two_earners_max", "14100", Unit.CHF, GUIDE, TWO_EARNERS),
                    both(
                            "health_own_share",
                            "5",
                            Unit.PERCENT,
                            GUIDE,
                            "S. 18, Krankheits- und Unfallkosten, Ziffer 22.1"),
                    state("diet_flat", "2500", Unit.CHF, "zstb_32_1", "Ziffer 2 b"),
                    federal("diet_flat", "2500", Unit.CHF, "estv_circular_11", "Ziffer 3.2.10"),
                    both("donation_min", "100", Unit.CHF, GUIDE, DONATIONS),
                    both("donation_rate", "20", Unit.PERCENT, GUIDE, DONATIONS),
                    state("child_deduction", "9400", Unit.CHF, GUIDE, CHILDREN),
                    federal("child_deduction", "6800", Unit.CHF, GUIDE, CHILDREN),
                    state("child_age", "18", Unit.YEARS, "zstb_34_1", "Rz 6"),
                    federal("child_age", "18", Unit.YEARS, GUIDE, CHILDREN),
                    federal(
                            "couple_deduction",
                            "2800",
                            Unit.CHF,
                            GUIDE,
                            "S. 20, Abzug für Ehegatten, Ziffer 24.3"),
                    both(
                            "debt_interest_extra",
                            "50000",
                            Unit.CHF,
                            GUIDE,
                            "S. 13, Schuldzinsen, Ziffer 12"),
                    both("withholding_rate", "35", Unit.PERCENT, FORM_340, "Code 540"));

    private Constants2026() {}

    private static RuleConstant state(
            String shortId, String value, Unit unit, String source, String place) {
        return constant(shortId + ".state", Column.STATE, value, unit, source, place);
    }

    private static RuleConstant federal(
            String shortId, String value, Unit unit, String source, String place) {
        return constant(shortId + ".federal", Column.FEDERAL, value, unit, source, place);
    }

    private static RuleConstant both(
            String shortId, String value, Unit unit, String source, String place) {
        return constant(shortId, Column.BOTH, value, unit, source, place);
    }

    private static RuleConstant constant(
            String shortId, Column column, String value, Unit unit, String source, String place) {
        return new RuleConstant(
                "ch-zh-tax.2026." + shortId,
                2026,
                column,
                new BigDecimal(value),
                unit,
                "ch-zh-tax.src." + source,
                place,
                READ_ON,
                Status.PRELIMINARY);
    }
}
