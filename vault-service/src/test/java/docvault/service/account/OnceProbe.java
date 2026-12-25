package docvault.service.account;

import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.web.ErrorCode;
import docvault.service.web.Idempotency;
import docvault.service.web.Idempotent;
import docvault.service.web.Needs;
import docvault.service.web.Refusal;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/** Create requests that exist only in the tests. The record is the vault of the user. */
@Singleton
@Path("/api/test-needs/once")
@Produces(MediaType.APPLICATION_JSON)
public class OnceProbe {

    /** With this name the request is refused after its record was made. */
    static final String REFUSED = "TEST-refused";

    private static final String CREATE =
            """
            INSERT INTO vault.vault (id, owner_sub) VALUES (?, current_setting('docvault.sub'))
            """;

    private static final String READ = "SELECT version FROM vault.vault WHERE id = ?";

    public record Made(UUID id, int version) {}

    public record Body(String name) {}

    private final Sql sql;
    private final Idempotency idempotency;
    private final AtomicInteger made = new AtomicInteger();

    private volatile Runnable inTheMiddle = () -> {};

    @Inject
    OnceProbe(Sql sql, Idempotency idempotency) {
        this.sql = sql;
        this.idempotency = idempotency;
    }

    /** Runs in the transaction, after the record is made. */
    void inTheMiddle(Runnable work) {
        inTheMiddle = work;
    }

    /** How often a record was made, also in a transaction that failed. */
    int made() {
        return made.get();
    }

    @POST
    @Needs(State.L)
    @Idempotent
    @Consumes(MediaType.APPLICATION_JSON)
    public Response make(Body body) {
        return Response.status(201).entity(once(body.name())).build();
    }

    /** Takes no body. */
    @POST
    @Needs(State.L)
    @Idempotent
    @Path("/{part}")
    public Response makePart() {
        return Response.status(202).entity(once("TEST-part")).build();
    }

    /** The planted fault: the annotation is forgotten. */
    @POST
    @Needs(State.L)
    @Path("/forgotten")
    public Response makeWithoutTheAnnotation() {
        return Response.status(201).entity(once("TEST-forgotten")).build();
    }

    private Made once(String name) {
        return sql.asUser(
                tx -> idempotency.once(tx, id -> create(tx, id, name), id -> read(tx, id)));
    }

    private Made create(Tx tx, UUID id, String name) {
        tx.update(CREATE, statement -> statement.setObject(1, id));
        made.incrementAndGet();
        inTheMiddle.run();
        if (REFUSED.equals(name)) {
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        }
        return read(tx, id).orElseThrow();
    }

    private static Optional<Made> read(Tx tx, UUID id) {
        return tx.one(
                READ,
                statement -> statement.setObject(1, id),
                row -> new Made(id, row.getInt("version")));
    }
}
