package docvault.service.web;

import docvault.service.db.Binder;
import docvault.service.db.Sql;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;

/** Reads the real table of the vaults: once with the filter of a DAO, and else without it. */
@Singleton
@Path("/api/test-isolation/vaults")
@Produces(MediaType.APPLICATION_JSON)
public class VaultProbe {

    private static final String MINE =
            """
            SELECT id FROM vault.vault
             WHERE id = ? AND owner_sub = current_setting('docvault.sub')
            """;

    private static final String ANY = "SELECT id FROM vault.vault WHERE id = ?";

    private static final String ALL = "SELECT id FROM vault.vault ORDER BY id";

    private static final String CHANGE =
            "UPDATE vault.vault SET version = version + 1 WHERE id = ?";

    private final Sql sql;

    @Inject
    VaultProbe(Sql sql) {
        this.sql = sql;
    }

    private Map<String, UUID> read(String statement, UUID vaultId) {
        return sql.asUser(tx ->
                        tx.one(
                                statement,
                                values -> values.setObject(1, vaultId),
                                row -> row.getObject("id", UUID.class)))
                .map(id -> Map.of("id", id))
                .orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND));
    }

    @GET
    @Needs(State.L)
    @Path("/filtered/{vaultId}")
    @Operation(operationId = "testVaultGet")
    public Map<String, UUID> filtered(@PathParam("vaultId") UUID vaultId) {
        return read(MINE, vaultId);
    }

    @GET
    @Needs(State.L)
    @Path("/planted/{vaultId}")
    @Operation(operationId = "testPlantedVaultGet")
    public Map<String, UUID> planted(@PathParam("vaultId") UUID vaultId) {
        return read(ANY, vaultId);
    }

    @GET
    @Needs(State.L)
    @Path("/planted")
    @Operation(operationId = "testPlantedVaultList")
    public Page<UUID> plantedList() {
        List<UUID> ids =
                sql.asUser(tx -> tx.list(ALL, Binder.NONE, row -> row.getObject("id", UUID.class)));
        return new Page<>(ids, ids.size(), 0, 50);
    }

    @POST
    @Needs(State.L)
    @Path("/planted/{vaultId}/changes")
    @Operation(operationId = "testPlantedVaultChange")
    public Map<String, UUID> plantedChange(@PathParam("vaultId") UUID vaultId) {
        int changed = sql.asUser(tx -> tx.update(CHANGE, values -> values.setObject(1, vaultId)));
        if (changed == 0) {
            throw new Refusal(ErrorCode.NOT_FOUND);
        }
        return Map.of("id", vaultId);
    }
}
