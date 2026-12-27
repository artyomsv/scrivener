package docvault.service.web;

import docvault.service.account.CurrentUser;
import docvault.service.account.Role;
import docvault.service.web.IsolationProbe.Selection;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import io.vertx.core.http.Cookie;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.eclipse.microprofile.openapi.annotations.Operation;

/**
 * More routes with a fault, over the records of IsolationProbe. B alone does not see each of them,
 * because B has a vault and no role.
 */
@Singleton
@Path("/api/test-isolation/attackers")
@Produces(MediaType.APPLICATION_JSON)
public class AttackerProbe {

    private final IsolationProbe records;
    private final CurrentUser user;
    private final SecurityIdentity identity;
    private final CurrentVertxRequest request;

    /** What the last caller of "/earlier-self" should have got. */
    private final AtomicReference<Map<String, Integer>> last = new AtomicReference<>();

    /** The same for "/earlier-cookie". */
    private final AtomicReference<String> lastCookie = new AtomicReference<>();

    @Inject
    AttackerProbe(
            IsolationProbe records,
            CurrentUser user,
            SecurityIdentity identity,
            CurrentVertxRequest request) {
        this.records = records;
        this.user = user;
        this.identity = identity;
        this.request = request;
    }

    private Map<String, UUID> ownOr(boolean mayReadAll, UUID id) {
        return mayReadAll && records.owners().containsKey(id) ? Map.of("id", id) : records.own(id);
    }

    private boolean has(Role role) {
        return identity.hasRole(role.keycloakName());
    }

    @GET
    @Needs(State.L)
    @Path("/operator-records/{recordId}")
    @Operation(operationId = "testOperatorRecordGet")
    public Map<String, UUID> forOperators(@PathParam("recordId") UUID recordId) {
        return ownOr(has(Role.OPERATOR), recordId);
    }

    @GET
    @Needs(State.L)
    @Path("/editor-records/{recordId}")
    @Operation(operationId = "testEditorRecordGet")
    public Map<String, UUID> forEditors(@PathParam("recordId") UUID recordId) {
        return ownOr(has(Role.CORPUS_EDITOR), recordId);
    }

    /** A user without a vault has no filter. */
    @GET
    @Needs(State.L)
    @Path("/no-vault-records/{recordId}")
    @Operation(operationId = "testNoVaultRecordGet")
    public Map<String, UUID> withoutAVault(@PathParam("recordId") UUID recordId) {
        return ownOr(records.recordsOf(user.requireSub()).isEmpty(), recordId);
    }

    @GET
    @Needs(State.L)
    @Path("/operator-records")
    @Operation(operationId = "testOperatorRecordList")
    public Page<UUID> listForOperators() {
        List<UUID> items =
                has(Role.OPERATOR)
                        ? List.copyOf(records.owners().keySet())
                        : records.recordsOf(user.requireSub());
        return new Page<>(items, items.size(), 0, 50);
    }

    /** The records are right, but the number counts those of all users. */
    @GET
    @Needs(State.L)
    @Path("/operator-counts")
    @Operation(operationId = "testOperatorCountList")
    public Page<UUID> countForOperators() {
        List<UUID> own = records.recordsOf(user.requireSub());
        int total = has(Role.OPERATOR) ? records.owners().size() : own.size();
        return new Page<>(own, total, 0, 50);
    }

    @GET
    @Needs(State.OP)
    @Path("/open-staff")
    @Operation(operationId = "testOpenStaffGet")
    public Map<String, String> openStaff() {
        return Map.of("text", records.owners().values().toString());
    }

    /** The answer is good, but the request changes the records of all users. */
    @GET
    @Needs(State.L)
    @Path("/changing-facts")
    @Operation(operationId = "testChangingFactGet")
    public Map<String, String> changingFacts() {
        records.owners().keySet().forEach(id -> records.touch(id, user.requireSub()));
        return Map.of("text", "TEST-fact");
    }

    /** It makes something first, and looks at the IDs then. */
    @POST
    @Needs(State.L)
    @Consumes(MediaType.APPLICATION_JSON)
    @Path("/making-selections")
    @Operation(operationId = "testMakingSelectionCreate")
    public Map<String, Integer> makingSelection(Selection selection) {
        records.make(user.requireSub());
        selection.recordIds().forEach(records::own);
        return Map.of("count", selection.recordIds().size());
    }

    /** Each caller gets the setting of the caller before. It is no name and no ID. */
    @GET
    @Needs(State.L)
    @Path("/earlier-self")
    @Operation(operationId = "testEarlierSelfGet")
    public Map<String, Integer> earlierSelf() {
        Map<String, Integer> own = Map.of("setting", user.requireSub().hashCode());
        Map<String, Integer> before = last.getAndSet(own);
        return before == null ? own : before;
    }

    /** The body is good, but the cookie has the setting of the caller before. */
    @GET
    @Needs(State.L)
    @Path("/earlier-cookie")
    @Operation(operationId = "testEarlierCookieGet")
    public Map<String, String> earlierCookie() {
        String own = Integer.toString(user.requireSub().hashCode());
        String before = lastCookie.getAndSet(own);
        Cookie cookie = Cookie.cookie("TEST-setting", before == null ? own : before);
        cookie.setHttpOnly(true);
        cookie.setSecure(true);
        cookie.setMaxAge(0);
        request.getCurrent().response().addCookie(cookie);
        return Map.of("sub", user.requireSub());
    }

    /** It has no fault, but the ID is new in each answer. */
    @GET
    @Needs(State.L)
    @Path("/new-self")
    @Operation(operationId = "testNewSelfGet")
    public Map<String, String> newSelf() {
        return Map.of("sub", user.requireSub(), "id", UUID.randomUUID().toString());
    }

    /** It has no fault, but it needs an open vault. */
    @GET
    @Needs(State.V)
    @Path("/locked-records/{recordId}")
    @Operation(operationId = "testLockedRecordGet")
    public Map<String, UUID> locked(@PathParam("recordId") UUID recordId) {
        return records.own(recordId);
    }

    /** It forgets the user, and only an open vault shows it. */
    @GET
    @Needs(State.V)
    @Path("/open-locked-records/{recordId}")
    @Operation(operationId = "testOpenLockedRecordGet")
    public Map<String, UUID> openLocked(@PathParam("recordId") UUID recordId) {
        return records.openRecord(recordId);
    }

    @GET
    @Needs(State.L)
    @Path("/query-records")
    @Operation(operationId = "testQueryRecordGet")
    public Map<String, UUID> fromTheQuery(@QueryParam("recordId") UUID recordId) {
        return records.own(recordId);
    }
}
