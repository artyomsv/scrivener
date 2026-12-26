package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.ValueFact;
import docvault.pack.chzhtax.rules.Formula.Result;
import docvault.pack.chzhtax.rules.JobCosts.YearConstants;
import docvault.pack.chzhtax.rules.JobFacts.Box;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/** Rule C07: the way to work, form 360, line 1. Only the limit depends on the column. */
record TravelCosts(YearConstants constants, Column column) {

    private static final String KIND = "travel_kind";
    private static final String PASS = "transport_pass";

    private static final String TICKET = "travel_ticket_cost";
    private static final String DAYS = "travel_days";
    private static final String KM = "travel_km_per_day";

    Result ticket(JobFacts job) {
        List<ValueFact> passes = job.values(PASS, "amount");
        List<DocumentFact> papers = job.papers(PASS);
        Box free = job.box("free_transport");
        boolean foreign =
                papers.stream().anyMatch(paper -> !Household.isOfAdults(job.facts(), paper));
        if (foreign && !free.crossed() && !job.isGiven(TICKET)) {
            return JobSteps.nothing(AssetTexts.OTHER_OWNER);
        }
        if (!isKind(job, "PUBLIC")) {
            boolean cost = !papers.isEmpty() || job.isGiven(TICKET);
            return cost && !(free.crossed() && free.sure())
                    ? JobSteps.nothing(GuideNotes.TRAVEL_TICKET)
                    : JobSteps.nothing();
        }
        if (free.crossed()) {
            return freeOfCost(free);
        }
        Optional<Money> own = job.amount(TICKET);
        if (papers.isEmpty() && own.isEmpty()) {
            return JobSteps.nothing(GuideNotes.ANSWER_MISSING);
        }
        // The own entry is for all tickets. Without it, a paper without its cost would be left out.
        if (!areCosts(passes, own)
                || (own.isEmpty() && !papers.stream().allMatch(TravelCosts::hasCost))) {
            return JobSteps.nothing(GuideNotes.TRAVEL_TICKET);
        }
        return ticket(
                job.who().own(TICKET), passes, own, paperDoubt(job, papers, own).or(free::doubt));
    }

    /** The own entry is for all tickets, so then no paper is asked. */
    private static Optional<String> paperDoubt(
            JobFacts job, List<DocumentFact> papers, Optional<Money> own) {
        if (own.isPresent()) {
            return Optional.empty();
        }
        if (SamePaper.isAmong(papers, "invoice_number", "valid_from")) {
            return Optional.of(GuideNotes.PAPER_TWICE);
        }
        int year = job.facts().year();
        boolean isOther =
                OtherYear.isAmong(papers, "valid_from", year)
                        || OtherYear.isAmong(papers, "valid_to", year);
        return isOther ? Optional.of(HealthTexts.OTHER_YEAR) : Optional.empty();
    }

    private static boolean hasCost(DocumentFact paper) {
        return !Paper.values(paper, "amount").isEmpty();
    }

    /** With a paper and an own entry both numbers stay visible, and the own entry counts. */
    private static Result ticket(
            String entry, List<ValueFact> passes, Optional<Money> own, Optional<String> doubt) {
        JobSteps steps = new JobSteps();
        BigDecimal sum =
                passes.stream()
                        .map(value -> value.money().orElseThrow().amount())
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (!passes.isEmpty()) {
            steps.add(
                    "travel_ticket",
                    sum,
                    passes.stream()
                            .map(value -> JobSteps.value(value, value.money().orElseThrow()))
                            .toList());
        }
        own.ifPresent(amount ->
                steps.add(
                        "travel_ticket_own",
                        amount.amount(),
                        List.of(JobSteps.reference(OwnForms.PREFIX + entry, amount))));
        boolean differ =
                !passes.isEmpty()
                        && own.filter(cost -> cost.amount().compareTo(sum) != 0).isPresent();
        return steps.round(differ ? Optional.of(GuideNotes.TRAVEL_TICKET) : doubt);
    }

    /** Another currency, no amount or a credit is no cost that the pack can use. */
    private static boolean areCosts(List<ValueFact> passes, Optional<Money> own) {
        return Stream.concat(passes.stream().map(ValueFact::money), own.stream().map(Optional::of))
                .allMatch(money ->
                        money.filter(cost ->
                                        cost.currency().equals(JobSteps.CHF)
                                                && cost.amount().signum() >= 0)
                                .isPresent());
    }

    Result bicycle(JobFacts job) {
        if (!isKind(job, "BICYCLE")) {
            return JobSteps.nothing();
        }
        Box free = job.box("free_transport");
        if (free.crossed()) {
            return freeOfCost(free);
        }
        RuleConstant flat = constants.of("travel_bicycle");
        return new JobSteps()
                .add("travel_bicycle", flat.value(), List.of(JobSteps.constant(flat)))
                .round(free.doubt());
    }

    /** Only with a reason: public transport is the rule, and the car is the exception. */
    Result motorVehicle(JobFacts job) {
        boolean car = isKind(job, "CAR");
        if (!car && !isKind(job, "MOTORCYCLE")) {
            return JobSteps.nothing();
        }
        Box free = job.box("free_transport");
        if (free.crossed()) {
            return freeOfCost(free);
        }
        Optional<BigDecimal> days = job.number(DAYS);
        Optional<BigDecimal> km = job.number(KM);
        if (days.isEmpty() || km.isEmpty() || job.text("travel_reason").isEmpty()) {
            return JobSteps.nothing(GuideNotes.ANSWER_MISSING);
        }
        RuleConstant rate = constants.of(car ? "travel_car_km" : "travel_motorcycle_km");
        RuleConstant usual = constants.of("travel_days_usual");
        List<Operand> operands =
                List.of(
                        JobSteps.answer(job.who().own(DAYS), days.get()),
                        JobSteps.constant(usual),
                        JobSteps.answer(job.who().own(KM), km.get()),
                        JobSteps.constant(rate));
        boolean many = days.get().compareTo(usual.value()) > 0;
        return new JobSteps()
                .add("travel_by_km", days.get().multiply(km.get()).multiply(rate.value()), operands)
                .round(many ? Optional.of(GuideNotes.TRAVEL_DAYS) : free.doubt());
    }

    /** The sum of the three lines above, but never more than the limit of the column. */
    Result total(JobFacts job, Map<String, Money> otherLines) {
        RuleConstant limit = constants.of("travel_limit", column);
        Box free = job.box("free_transport");
        if (free.crossed()) {
            return free(free).limit(limit).round(free.doubt(), Optional.of(GuideNotes.TRAVEL_FREE));
        }
        Optional<String> open =
                open(job, 1, ticket(job), otherLines)
                        .or(() -> open(job, 4, motorVehicle(job), otherLines));
        if (open.isPresent()) {
            return JobSteps.nothing(open.get());
        }
        if (otherLines.isEmpty()) {
            return JobSteps.nothing();
        }
        List<Operand> operands = new ArrayList<>();
        BigDecimal sum = BigDecimal.ZERO;
        for (Map.Entry<String, Money> line : otherLines.entrySet()) {
            operands.add(JobSteps.reference(line.getKey(), line.getValue()));
            sum = sum.add(line.getValue().amount());
        }
        return new JobSteps().add("travel_sum", sum, operands).limit(limit).round(free.doubt());
    }

    /** The note of a line that has no amount yet. A sum without it would look complete. */
    private Optional<String> open(
            JobFacts job, int line, Result result, Map<String, Money> otherLines) {
        boolean known =
                !result.steps().isEmpty()
                        || otherLines.containsKey(JobCosts.lineId(job.who(), column, line));
        return known ? Optional.empty() : result.doubt();
    }

    private static Result freeOfCost(Box box) {
        return free(box).round(box.doubt(), Optional.of(GuideNotes.TRAVEL_FREE));
    }

    private static JobSteps free(Box box) {
        return new JobSteps()
                .add(
                        "travel_free",
                        BigDecimal.ZERO,
                        box.values().stream().map(JobSteps::box).toList());
    }

    private static boolean isKind(JobFacts job, String kind) {
        return job.text(KIND).filter(kind::equals).isPresent();
    }
}
