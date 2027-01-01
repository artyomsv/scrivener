package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.Login;
import docvault.service.session.SessionsEnded;
import docvault.service.web.TestClock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** How long a plan is in the memory (docs/spec/05, section 18.1). */
@Covers({"FR-09", "NFR-14"})
class ExportPlansTest {

    private static final Duration LIFE = Duration.ofHours(4);
    private static final Duration MOMENT = Duration.ofNanos(1);

    private static final String DESKTOP = "TEST-desktop";
    private static final String PHONE = "TEST-phone";

    private final TestClock clock = new TestClock();
    private final List<Runnable> timers = new ArrayList<>();
    private final ExportPlans plans =
            new ExportPlans(
                    LIFE,
                    clock,
                    (time, work) -> {
                        assertEquals(LIFE, time);
                        timers.add(work);
                    });

    @BeforeEach
    void stopTheClock() {
        clock.stop();
    }

    @Test
    void aPlanEndsAfterFourHours() {
        ExportId id = keep("TEST-a", DESKTOP);

        clock.move(LIFE.minus(MOMENT));
        assertTrue(has("TEST-a", id));
        clock.move(MOMENT);
        assertFalse(has("TEST-a", id));
        assertEquals(0, plans.size());
    }

    /** The person never comes back, and nobody makes another export. */
    @Test
    void anOldPlanLeavesTheMemoryByItself() {
        keep("TEST-a", DESKTOP);
        clock.move(LIFE.minus(MOMENT));
        keep("TEST-b", DESKTOP);

        clock.move(MOMENT);
        assertEquals(2, plans.size());
        timers.getFirst().run();
        assertEquals(1, plans.size());
        clock.move(LIFE.minus(MOMENT));
        timers.getLast().run();
        assertEquals(0, plans.size());
    }

    @Test
    void aNewExportEndsTheOlderOneOfThisPersonOnly() {
        ExportId first = keep("TEST-a", DESKTOP);
        ExportId other = keep("TEST-b", DESKTOP);

        ExportId second = keep("TEST-a", PHONE);

        assertFalse(has("TEST-a", first));
        assertTrue(has("TEST-a", second));
        assertTrue(has("TEST-b", other));
    }

    @Test
    void theIdOfAnotherPersonGivesNothing() {
        ExportId ofA = keep("TEST-a", DESKTOP);
        ExportId ofB = keep("TEST-b", DESKTOP);

        assertFalse(has("TEST-b", ofA));
        assertFalse(has("TEST-a", ofB));
        assertFalse(has("TEST-c", ofA));
        assertTrue(has("TEST-a", ofA));
    }

    @Test
    void lockEverywhereEndsThePlanOfThisPersonInEachLogin() {
        ExportId ofA = keep("TEST-a", DESKTOP);
        ExportId ofB = keep("TEST-b", DESKTOP);

        plans.ended(new SessionsEnded("TEST-a", Optional.empty()));

        assertFalse(has("TEST-a", ofA));
        assertTrue(has("TEST-b", ofB));
    }

    @Test
    void aLogoutEndsOnlyThePlanOfItsLogin() {
        ExportId id = keep("TEST-a", DESKTOP);

        plans.ended(new SessionsEnded("TEST-a", Optional.of(PHONE)));
        assertTrue(has("TEST-a", id));
        plans.ended(new SessionsEnded("TEST-a", Optional.of(DESKTOP)));
        assertFalse(has("TEST-a", id));
    }

    /** The request has seen an open session, and then all sessions ended. */
    @Test
    void aRequestThatRunsDuringTheEndKeepsNoPlan() {
        try (ExportPlans.Request ofA = plans.start(login("TEST-a", DESKTOP));
                ExportPlans.Request ofB = plans.start(login("TEST-b", DESKTOP))) {
            plans.ended(new SessionsEnded("TEST-a", Optional.empty()));
            ExportPlan plan = plan();

            assertFalse(ofA.keep(plan));
            assertFalse(has("TEST-a", plan.id()));
            assertTrue(ofB.keep(plan));
        }

        assertTrue(has("TEST-a", keep("TEST-a", DESKTOP)), "the next request is a new one");
    }

    /** L88. The person of the oldest plan must prepare the export again. */
    @Test
    void oneMoreThanTheLimitEndsTheOldest() {
        List<ExportId> ids = new ArrayList<>();
        for (int user = 0; user < ExportPlans.MOST_PLANS; user++) {
            ids.add(keep("TEST-" + user, DESKTOP));
        }
        // A new plan of a person who has one takes no other place, and it is the newest then.
        ids.set(0, keep("TEST-0", DESKTOP));
        for (int user = 0; user < ExportPlans.MOST_PLANS; user++) {
            assertTrue(has("TEST-" + user, ids.get(user)));
        }

        ExportId next = keep("TEST-next", DESKTOP);

        assertEquals(ExportPlans.MOST_PLANS, plans.size());
        assertTrue(has("TEST-next", next));
        assertTrue(has("TEST-0", ids.getFirst()));
        assertFalse(has("TEST-1", ids.get(1)));
        assertTrue(has("TEST-2", ids.get(2)));
    }

    private ExportId keep(String sub, String sid) {
        ExportPlan plan = plan();
        try (ExportPlans.Request request = plans.start(login(sub, sid))) {
            assertTrue(request.keep(plan));
        }
        return plan.id();
    }

    private boolean has(String sub, ExportId id) {
        return plans.find(sub, id).isPresent();
    }

    private static ExportPlan plan() {
        return ExportPlan.of(List.of(), 1);
    }

    private static Login login(String sub, String sid) {
        return new Login(sub, sid, Instant.EPOCH, true, "TEST", "TEST");
    }
}
