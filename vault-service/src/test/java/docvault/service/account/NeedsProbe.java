package docvault.service.account;

import docvault.service.web.Needs;
import docvault.service.web.State;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.MediaType;

/** One REST method for each state that needs a login. The answer stands for data of a person. */
@Path("/api/test-needs")
public class NeedsProbe {

    static final String DATA = "CANARY-data";

    @GET
    @Needs(State.L)
    @Path("/login")
    public String login() {
        return DATA;
    }

    @GET
    @Needs(State.S)
    @Path("/vault")
    public String vault() {
        return DATA;
    }

    @GET
    @Needs(State.V)
    @Path("/open")
    public String open() {
        return DATA;
    }

    @POST
    @Needs(State.V)
    @Consumes(MediaType.APPLICATION_JSON)
    @Path("/open")
    public String open(Body body) {
        return DATA;
    }

    @GET
    @Needs(State.CE)
    @Path("/editor")
    public String editor() {
        return DATA;
    }

    @POST
    @Needs(State.OP)
    @Consumes(MediaType.APPLICATION_JSON)
    @Path("/operator")
    public String operator(Body body) {
        return DATA;
    }

    public record Body(String name) {}
}
