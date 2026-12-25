package docvault.service.web;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.exc.InvalidDefinitionException;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.fasterxml.jackson.databind.type.TypeFactory;
import io.quarkus.oidc.OIDCException;
import io.quarkus.security.ForbiddenException;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Paths that exist only in the tests. */
@Path("/api/test")
public class TestResource {

    public enum Kind {
        TEST_A,
        TEST_B
    }

    // holds content
    public record Item(String label) {
        @Override
        public String toString() {
            return "Item";
        }
    }

    /** One field of each kind that a request can have. */
    // holds content
    public record Body(
            String name,
            UUID recordId,
            Integer number,
            Boolean active,
            Kind kind,
            LocalDate day,
            Instant at,
            List<Item> items,
            Map<String, UUID> byName) {
        @Override
        public String toString() {
            return "Body";
        }
    }

    public record Checked(String label) {
        public Checked {
            if (label == null) {
                throw Refusal.ofField("label", FieldCode.REQUIRED);
            }
            if (label.equals("TEST-fault")) {
                throw new IllegalStateException("CANARY-message");
            }
        }
    }

    private final Paging paging;

    @Inject
    TestResource(Paging paging) {
        this.paging = paging;
    }

    @GET
    @Needs(State.A)
    @Path("/codes/{code}")
    public String refuse(@PathParam("code") String code) {
        throw new Refusal(ErrorCode.valueOf(code));
    }

    @GET
    @Needs(State.A)
    @Path("/waits")
    public String refuseWithATime() {
        throw new Refusal(ErrorCode.TOO_MANY_REQUESTS, Duration.ofMinutes(10));
    }

    @GET
    @Needs(State.A)
    @Path("/failures")
    public String fail() {
        throw new IllegalStateException(
                "CANARY-message", new IllegalArgumentException("CANARY-cause"));
    }

    /** A resource asks Quarkus for a new token, and Keycloak does not answer. */
    @GET
    @Needs(State.A)
    @Path("/tokens")
    public String failWithoutKeycloak() {
        throw new OIDCException("CANARY-message");
    }

    /** Our own code reads wrong JSON, for example from a store. */
    @GET
    @Needs(State.A)
    @Path("/stored-json")
    public String readWrongJson() throws IOException {
        throw InvalidFormatException.from(null, "CANARY-message", "CANARY-value", UUID.class);
    }

    @GET
    @Needs(State.A)
    @Path("/json-definitions")
    public String readWithoutADefinition() throws IOException {
        throw InvalidDefinitionException.from(
                (JsonParser) null, "CANARY-message", TypeFactory.unknownType());
    }

    @GET
    @Needs(State.A)
    @Path("/roles")
    public String refuseTheRole() {
        throw new ForbiddenException("CANARY-message");
    }

    @GET
    @Needs(State.A)
    @Path("/records/{recordId}")
    public Map<String, UUID> repeat(@PathParam("recordId") UUID recordId) {
        return Map.of("recordId", recordId);
    }

    @GET
    @Needs(State.A)
    @Path("/pages")
    public Page<String> page(
            @QueryParam("offset") String offset, @QueryParam("limit") String limit) {
        return Page.of(paging.read(offset, limit), List.of("TEST-item"), 1);
    }

    @POST
    @Needs(State.A)
    @Consumes(MediaType.APPLICATION_JSON)
    @Path("/bodies")
    public void take(Body body) {}

    @POST
    @Needs(State.A)
    @Consumes(MediaType.APPLICATION_JSON)
    @Path("/checked")
    public void take(Checked body) {}
}
