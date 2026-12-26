package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.Inputs2026.MAIN_JOB;
import static docvault.pack.chzhtax.rules.LineInputs.line;

import java.util.List;

/** The inputs of form 360, the costs of a job. */
final class JobInputs2026 {

    private static final String SALARY = "salary_certificate";

    private JobInputs2026() {}

    static List<LineInputs> jobCosts(Who who) {
        int base = who.code(200, 20);
        return List.of(
                job(who, 1)
                        .paper("transport_pass", "amount")
                        .always("transport_pass")
                        .asks(who.own("travel_kind"))
                        .entries(who.own("travel_ticket_cost"))
                        .build(),
                job(who, 2).asks(who.own("travel_kind")).build(),
                job(who, 4)
                        .asks(who.own("travel_kind"))
                        .entries(
                                who.own("travel_days"),
                                who.own("travel_km_per_day"),
                                who.own("travel_reason"))
                        .build(),
                job(who, 5)
                        .paper(SALARY, "free_transport", MAIN_JOB)
                        .answers(who.own("travel_kind"))
                        .lines("job_costs", base + 1, base + 2, base + 4)
                        .build(),
                job(who, 6).paper(SALARY, "canteen", MAIN_JOB).asks(who.own("meal_days")).build(),
                job(who, 8).paper(SALARY, "canteen", MAIN_JOB).asks(who.own("meal_days")).build(),
                job(who, 10).asks(who.own("shift_days")).build(),
                job(who, 12).lines("income", who.code(100, 1)).build(),
                job(who, 13)
                        .entries(who.own("job_costs_actual"))
                        .compared("income", who.code(100, 1))
                        .build(),
                job(who, 16).lines("income", who.code(102, 1)).build(),
                job(who, 17)
                        .entries(who.own("side_job_costs_actual"))
                        .compared("income", who.code(102, 1))
                        .build(),
                jobTotal(who));
    }

    private static LineInputs jobTotal(Who who) {
        int base = who.code(200, 20);
        return job(who, 20)
                .lines("job_costs", base + 5, base + 6, base + 8, base + 10, base + 12, base + 13)
                .lines("job_costs", who.code(2860, 1), base + 16, base + 17)
                .build();
    }

    private static LineInputs.Builder job(Who who, int line) {
        return line("job_costs", who.code(200, 20) + line).person(who);
    }
}
