package docvault.pack.chzhtax.rules;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** The lines without support for 2026, by the names of the lines in form 300. */
final class Open2026 {

    private static final List<OpenTopic> TOPICS =
            List.of(
                    topic("PENSION", Who.ONE, "income.130", "income.134"),
                    topic("PENSION", Who.TWO, "income.131", "income.136"),
                    topic("REAL_ESTATE", Who.ANY, "income.188", "assets.421", "assets.422"),
                    topic(
                            "ALIMONY",
                            Who.ANY,
                            "income.160",
                            "income.161",
                            "deductions.254",
                            "deductions.255"),
                    topic("SELF_EMPLOYMENT", Who.ONE, "income.120", "income.122", "assets.430"),
                    topic("SELF_EMPLOYMENT", Who.TWO, "income.121", "income.123", "assets.430"),
                    topic("INHERITANCE", Who.ANY, "assets.516", "assets.519"),
                    topic("DISABILITY", Who.ANY, "deductions.3160"),
                    topic("FOREIGN", Who.ANY, "income_total.396", "assets.496"),
                    topic("CAPITAL_BENEFIT", Who.ANY, "assets.510"));

    static final OpenRules RULES =
            new OpenRules(
                    TOPICS,
                    Map.of("children_outside_household", "income_total.372"),
                    Set.of("deductions.376", "income_total.370"));

    private Open2026() {}

    private static OpenTopic topic(String word, Who who, String... lines) {
        return new OpenTopic(word, who, List.of(lines));
    }
}
