package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.stack.PartSearch.Seen;
import docvault.stack.Report.Hit;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * T-DOC-22: no readable byte of a part of an export is on a disk of a container, while the part is
 * on its way and after it. The part is larger than all buffers, and its client is slow.
 */
@Tag("export")
@Covers({"FR-09", "NFR-62"})
class ExportDiskTest {

    private static ExportRun run;

    @BeforeAll
    static void exportTheVault() throws Exception {
        run = ExportRun.once();
    }

    static Set<String> services() {
        return PartSearch.SERVICES;
    }

    /** web, vault-service, the storage and the database, each with its own result. */
    @ParameterizedTest
    @MethodSource("services")
    void noContainerKeepsAPartThatIsOnItsWay(String service) {
        assertEquals(Set.of(), run.during().of(service), service + " in the middle of a part");
        assertEquals(Set.of(), run.afterPartOne().of(service), service + " after a part");
    }

    /** All containers of the stack, also Keycloak and the jobs. */
    @Test
    void noLogAndNoDiskHoldsAPartAfterTheStop() {
        assertEquals(Set.of(), run.afterTheStop().leaks());
    }

    @Test
    void theSearchReadsEachPlace() {
        for (Seen seen : List.of(run.during(), run.afterPartOne(), run.afterTheStop())) {
            assertEquals(Set.of(), seen.missed());
            assertEquals(Set.of(), seen.faults());
        }
    }

    /** A program that keeps the whole part takes it at once, and then this is red too. */
    @Test
    void theSearchLooksInTheMiddleOfThePart() {
        assertTrue(run.rest().notSent() > 0, "the service has more than the buffers hold");
        assertTrue(run.rest().waiting() > 0, "the service waits for web");
    }

    /** The planted fault: with this setting of nginx the search is red. */
    @Test
    void aProxyThatKeepsAPartIsFound() {
        Set<Hit> hits = run.keptByWeb();

        assertFalse(hits.isEmpty());
        assertTrue(
                hits.stream().allMatch(hit -> hit.place().endsWith(": open files")),
                hits::toString);
    }
}
