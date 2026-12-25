package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.AppState;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@Covers("NFR-14")
class NeededStatesTest {

    @Path("/api/TEST-records")
    private interface Records {
        @GET
        @Needs(State.L)
        void list();

        @GET
        @Needs(State.V)
        @Path("/{recordId}")
        void one();

        @DELETE
        @Needs(State.S)
        @Path("/{otherId}")
        void delete();

        @POST
        @Needs(State.OP)
        @Path("/query")
        void query();

        void noRestMethod();
    }

    @Path("/api/TEST")
    private interface WithoutNeeds {
        @GET
        void one();
    }

    /** JAX-RS leads all methods to the object that it gives back, and nobody would check them. */
    @Path("/api/TEST")
    private interface WithoutMethod {
        @Needs(State.A)
        @Path("/part")
        Object part();
    }

    @Test
    void eachPathHasItsMethodsWithTheirStates() {
        NeededStates states = new NeededStates(List.of(Records.class, String.class));

        assertEquals(Map.of("GET", State.L), states.of("/api/TEST-records"));
        assertEquals(
                Map.of("GET", State.V, "DELETE", State.S), states.of("/api/TEST-records/TEST-1"));
        assertEquals(Map.of("POST", State.OP), states.of("/api/TEST-records/query"));
        assertEquals(Map.of(), states.of("/api/TEST-records/TEST-1/more"));
    }

    @Test
    void theServiceDoesNotStartWithAnUncheckedMethod() {
        for (Class<?> type : List.<Class<?>>of(WithoutNeeds.class, WithoutMethod.class)) {
            IllegalStateException failure =
                    assertThrows(
                            IllegalStateException.class, () -> new NeededStates(List.of(type)));
            assertTrue(failure.getMessage().contains("@Needs"), failure::getMessage);
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"/api/account", "/api/account/deletion", "/api/access-log", "/api/changes"})
    void theseWorkWhileTheAccountIsDeleted(String path) {
        assertEquals(Optional.empty(), NeedsFilter.faultOf(State.L, path, AppState.CLOSING));
        assertEquals(
                Optional.of(ErrorCode.ACCOUNT_CLOSING),
                NeedsFilter.faultOf(State.L, path + "/more", AppState.CLOSING));
    }

    /** Until the vault session exists, a path with state V never answers. */
    @ParameterizedTest
    @CsvSource({
        "NO_VAULT, VAULT_LOCKED",
        "SETUP, VAULT_LOCKED",
        "LOCKED, VAULT_LOCKED",
        "CLOSING, ACCOUNT_CLOSING"
    })
    void noStateOpensAVault(AppState state, ErrorCode fault) {
        assertEquals(Optional.of(fault), NeedsFilter.faultOf(State.V, "/api/TEST-records", state));
    }
}
