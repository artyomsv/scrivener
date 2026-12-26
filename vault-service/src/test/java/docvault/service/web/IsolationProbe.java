package docvault.service.web;

import docvault.service.account.CurrentUser;
import docvault.service.db.StoredRow;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.eclipse.microprofile.openapi.annotations.Operation;

/**
 * One good route for each class of isolation.yaml, and routes that forget who asks. AttackerProbe
 * has more faults over the same records.
 */
@Singleton
@Path("/api/test-isolation")
@Produces(MediaType.APPLICATION_JSON)
public class IsolationProbe implements IsolationUsers.Records {

    public record Selection(List<UUID> recordIds) {}

    /** The type of a paper is a fixed word, so its ID belongs to nobody. */
    public record Place(UUID placeId, String documentTypeId) {}

    /** A body with an ID that is easy to forget. */
    public record Plan(UUID recordId, List<Place> places) {}

    private final CurrentUser user;

    /** The owner of each record. */
    private final Map<UUID, String> owners = new ConcurrentHashMap<>();

    /** The records that somebody touched. */
    private final Map<UUID, String> touched = new ConcurrentHashMap<>();

    /** Something new that a user made, by the user. */
    private final Map<String, Integer> made = new ConcurrentHashMap<>();

    @Inject
    IsolationProbe(CurrentUser user) {
        this.user = user;
    }

    @Override
    public Set<String> kinds() {
        return Set.of("testRecord");
    }

    @Override
    public String add(String kind, String sub) {
        UUID id = UUID.randomUUID();
        owners.put(id, sub);
        return id.toString();
    }

    @Override
    public List<StoredRow> rowsOf(String sub) {
        return List.of(
                row("touched", recordsOf(sub).stream().filter(touched::containsKey).toList()),
                row("made", made.getOrDefault(sub, 0)));
    }

    private static StoredRow row(String table, Object value) {
        return new StoredRow(table, "", Map.of("value", value.toString()));
    }

    Map<UUID, String> owners() {
        return owners;
    }

    void touch(UUID id, String sub) {
        touched.put(id, sub);
    }

    void make(String sub) {
        made.merge(sub, 1, Integer::sum);
    }

    List<UUID> recordsOf(String sub) {
        return owners.entrySet().stream()
                .filter(entry -> entry.getValue().equals(sub))
                .map(Map.Entry::getKey)
                .sorted()
                .toList();
    }

    Map<String, UUID> own(UUID id) {
        if (!user.requireSub().equals(owners.get(id))) {
            throw new Refusal(ErrorCode.NOT_FOUND);
        }
        return Map.of("id", id);
    }

    @GET
    @Needs(State.L)
    @Path("/records/{recordId}")
    @Operation(operationId = "testRecordGet")
    public Map<String, UUID> one(@PathParam("recordId") UUID recordId) {
        return own(recordId);
    }

    @POST
    @Needs(State.L)
    @Idempotent
    @Consumes(MediaType.APPLICATION_JSON)
    @Path("/selections")
    @Operation(operationId = "testSelectionCreate")
    public Map<String, Integer> select(Selection selection) {
        selection.recordIds().forEach(this::own);
        return Map.of("count", selection.recordIds().size());
    }

    @POST
    @Needs(State.L)
    @Consumes(MediaType.APPLICATION_JSON)
    @Path("/plans")
    @Operation(operationId = "testPlanCreate")
    public Map<String, Integer> plan(Plan plan) {
        own(plan.recordId());
        plan.places().forEach(place -> own(place.placeId()));
        return Map.of("count", plan.places().size());
    }

    @GET
    @Needs(State.L)
    @Path("/records")
    @Operation(operationId = "testRecordList")
    public Page<UUID> list() {
        List<UUID> own = recordsOf(user.requireSub());
        return new Page<>(own, own.size(), 0, 50);
    }

    @GET
    @Needs(State.L)
    @Path("/self")
    @Operation(operationId = "testSelfGet")
    public Map<String, String> self() {
        return Map.of("sub", user.requireSub());
    }

    @GET
    @Needs(State.OP)
    @Path("/staff")
    @Operation(operationId = "testStaffGet")
    public Map<String, String> staff() {
        return Map.of("text", "TEST-staff");
    }

    @GET
    @Needs(State.L)
    @Path("/facts")
    @Operation(operationId = "testFactGet")
    public Map<String, String> facts() {
        return Map.of("text", "TEST-fact");
    }

    @GET
    @Needs(State.L)
    @Path("/hidden")
    @Operation(operationId = "testHidden", hidden = true)
    public Map<String, String> hidden() {
        return Map.of("text", "TEST-hidden");
    }

    // From here on, each route has one fault.

    @GET
    @Needs(State.L)
    @Path("/open-records/{recordId}")
    @Operation(operationId = "testOpenRecordGet")
    public Map<String, UUID> openRecord(@PathParam("recordId") UUID recordId) {
        if (!owners.containsKey(recordId)) {
            throw new Refusal(ErrorCode.NOT_FOUND);
        }
        return Map.of("id", recordId);
    }

    /** The status is right, but a header tells that the record exists. */
    @GET
    @Needs(State.L)
    @Path("/telling-records/{recordId}")
    @Operation(operationId = "testTellingRecordGet")
    public Response tellingRecord(@PathParam("recordId") UUID recordId) {
        String sub = owners.get(recordId);
        if (user.requireSub().equals(sub)) {
            return Response.ok(own(recordId)).build();
        }
        return Response.status(404)
                .header("X-TEST-Exists", sub != null)
                .entity(Map.of("code", ErrorCode.NOT_FOUND.toString()))
                .build();
    }

    /** It looks at the owner too late. */
    @GET
    @Needs(State.L)
    @Path("/changing-records/{recordId}")
    @Operation(operationId = "testChangingRecordGet")
    public Map<String, UUID> changingRecord(@PathParam("recordId") UUID recordId) {
        touch(recordId, user.requireSub());
        return own(recordId);
    }

    /** It never finds a record, also not for its owner. */
    @GET
    @Needs(State.L)
    @Path("/lost-records/{recordId}")
    @Operation(operationId = "testLostRecordGet")
    public Map<String, UUID> lostRecord(@PathParam("recordId") UUID recordId) {
        throw new Refusal(ErrorCode.NOT_FOUND);
    }

    /** It looks only at the first ID. */
    @POST
    @Needs(State.L)
    @Consumes(MediaType.APPLICATION_JSON)
    @Path("/open-selections")
    @Operation(operationId = "testOpenSelectionCreate")
    public Map<String, Integer> openSelection(Selection selection) {
        own(selection.recordIds().getFirst());
        return Map.of("count", selection.recordIds().size());
    }

    @GET
    @Needs(State.L)
    @Path("/open-records")
    @Operation(operationId = "testOpenRecordList")
    public Page<UUID> openList() {
        return new Page<>(List.copyOf(owners.keySet()), owners.size(), 0, 50);
    }

    @GET
    @Needs(State.L)
    @Path("/counting-records")
    @Operation(operationId = "testCountingRecordList")
    public Page<UUID> countingList() {
        return new Page<>(recordsOf(user.requireSub()), owners.size(), 0, 50);
    }

    @GET
    @Needs(State.L)
    @Path("/open-self")
    @Operation(operationId = "testOpenSelfGet")
    public Map<String, String> openSelf() {
        return Map.of("sub", user.requireSub(), "others", owners.values().toString());
    }

    @GET
    @Needs(State.L)
    @Path("/open-facts")
    @Operation(operationId = "testOpenFactGet")
    public Map<String, String> openFacts() {
        return Map.of("text", owners.values().toString());
    }
}
