package docvault.service.export;

import docvault.service.account.Login;
import docvault.service.document.UploadId;
import docvault.service.session.SessionsEnded;
import docvault.service.web.SteadyClock;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/**
 * The export plans of all users, max one for each (docs/spec/05, section 18.1). They are only here,
 * so a restart ends them all. A lock ends none: the next part needs an open vault anyway.
 */
@Singleton
public class ExportPlans {

    // L88
    static final int MOST_PLANS = 20;

    /**
     * A plan and its person.
     *
     * @param sid the login that asked for it
     * @param damaged the uploads whose file broke a part
     */
    private record Kept(
            String sub, String sid, ExportPlan plan, long endsAt, Set<UploadId> damaged) {

        private boolean isOf(SessionsEnded event) {
            return event.isOf(sub, sid);
        }

        @Override
        public String toString() {
            return "Kept[]";
        }
    }

    /**
     * A request that makes a plan. "Lock everywhere" can come after the request has looked at its
     * session, and before the plan is here. Then the plan must not stay.
     */
    final class Request implements AutoCloseable {

        private final Login login;
        private boolean isEnded;

        private Request(Login login) {
            this.login = login;
        }

        /** Takes the place of the older plan of this person. False when the request came late. */
        boolean keep(ExportPlan plan) {
            return ExportPlans.this.keep(this, plan);
        }

        @Override
        public void close() {
            forget(this);
        }
    }

    private final Duration life;
    private final SteadyClock clock;
    private final BiConsumer<Duration, Runnable> later;

    /** By the user. The oldest plan is the first one, and it also ends first. */
    private final Map<String, Kept> plans = new LinkedHashMap<>();

    private final Set<Request> running = new HashSet<>();

    @Inject
    ExportPlans(ExportLimits limits, SteadyClock clock) {
        this(limits.planTtl(), clock, ExportPlans::runLater);
    }

    /**
     * For a test.
     *
     * @param later runs the work in another thread after this time
     */
    ExportPlans(Duration life, SteadyClock clock, BiConsumer<Duration, Runnable> later) {
        this.life = life;
        this.clock = clock;
        this.later = later;
    }

    private static void runLater(Duration time, Runnable work) {
        CompletableFuture.delayedExecutor(time.toMillis(), TimeUnit.MILLISECONDS).execute(work);
    }

    /** Before the request looks at its session. The caller closes it. */
    synchronized Request start(Login login) {
        Request request = new Request(login);
        running.add(request);
        return request;
    }

    private synchronized void forget(Request request) {
        running.remove(request);
    }

    private synchronized boolean keep(Request request, ExportPlan plan) {
        if (request.isEnded) {
            return false;
        }
        dropOld();
        String sub = request.login.sub();
        // Out first, so that the new one is the last in the order.
        plans.remove(sub);
        if (plans.size() >= MOST_PLANS) {
            plans.remove(plans.keySet().iterator().next());
        }
        long endsAt = clock.nanoTime() + life.toNanos();
        plans.put(sub, new Kept(sub, request.login.sid(), plan, endsAt, new HashSet<>()));
        // Else the plan of a person who never comes back stays until the next export.
        later.accept(life, this::dropOld);
        return true;
    }

    /** Empty for an unknown ID, for the ID of another user, and after the end of the plan. */
    public synchronized Optional<ExportPlan> find(String sub, ExportId id) {
        return kept(sub, id).map(Kept::plan);
    }

    private Optional<Kept> kept(String sub, ExportId id) {
        dropOld();
        // Planted fault 3: the plan of another user is found too.
        return plans.values().stream()
                .filter(kept -> !sub.isEmpty() && kept.plan().id().equals(id))
                .findFirst();
    }

    /**
     * Remembers a file that broke a part. Each new try of the part would break at the same place,
     * so the next one leaves the file out and says it. A plan that has ended needs no such note.
     */
    synchronized void addDamaged(String sub, ExportId id, UploadId upload) {
        kept(sub, id).ifPresent(kept -> kept.damaged().add(upload));
    }

    synchronized Set<UploadId> damagedOf(String sub, ExportId id) {
        return kept(sub, id).map(kept -> Set.copyOf(kept.damaged())).orElse(Set.of());
    }

    private synchronized void dropOld() {
        long now = clock.nanoTime();
        Iterator<Kept> oldestFirst = plans.values().iterator();
        while (oldestFirst.hasNext() && now - oldestFirst.next().endsAt() >= 0) {
            oldestFirst.remove();
        }
    }

    synchronized void ended(@Observes SessionsEnded event) {
        plans.values().removeIf(kept -> kept.isOf(event));
        for (Request request : running) {
            request.isEnded |= event.isOf(request.login.sub(), request.login.sid());
        }
    }

    /** How many plans are in the memory, also old ones. */
    synchronized int size() {
        return plans.size();
    }
}
