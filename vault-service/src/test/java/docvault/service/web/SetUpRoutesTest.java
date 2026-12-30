package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * NeedsFilter answers vault_setup_incomplete only for a route with the state V. A route with the
 * state L or S works during the set-up. If it could store data, a new start of the set-up would
 * delete this data with the vault. So each such route has a name here.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-11", "NFR-10"})
class SetUpRoutesTest {

    /** Add a route only when it stores nothing that belongs to a vault. */
    private static final Set<String> STORE_NOTHING_IN_THE_VAULT =
            Set.of(
                    "accountChange",
                    "accountDelete",
                    "accountDeletionCancel",
                    "accountGet",
                    "aiProviderList",
                    "changesGet");

    private static final List<String> OF_THE_SET_UP = List.of("/api/vault", "/api/auth", "/api/me");

    private static Set<String> openDuringTheSetUp(Collection<ApiOperation> operations) {
        Set<String> found = new TreeSet<>();
        for (ApiOperation operation : operations) {
            boolean isKnown =
                    OF_THE_SET_UP.stream()
                            .anyMatch(path ->
                                    operation.path().equals(path)
                                            || operation.path().startsWith(path + "/"));
            if (!isKnown && Set.of(State.L, State.S).contains(operation.needs())) {
                found.add(operation.id());
            }
        }
        return found;
    }

    private static List<ApiOperation> ofTheProduct() throws IOException {
        return ApiOperation.all().values().stream().filter(ApiOperation::isOfTheProduct).toList();
    }

    @Test
    void eachRouteThatWorksDuringTheSetUpIsNamed() throws IOException {
        assertEquals(STORE_NOTHING_IN_THE_VAULT, openDuringTheSetUp(ofTheProduct()));
    }

    /** The planted fault: a route for data that forgets its state V. */
    @Test
    void aRouteForDataWithAWrongStateIsFound() throws IOException {
        ApiOperation filing = ApiOperation.all().get("filingCreate");

        for (State state : List.of(State.L, State.S)) {
            assertEquals(
                    Set.of("filingCreate"), openDuringTheSetUp(List.of(filing.claiming(state))));
        }
        assertEquals(Set.of(), openDuringTheSetUp(List.of(filing)));
    }
}
