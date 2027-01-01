package docvault.stack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What a thief takes from a running stack: all databases, the files of the storage and all secrets
 * of the server.
 *
 * @param rows of the database of the app
 * @param files of the vaults, by their names in the storage
 * @param values all that could be a key
 */
// holds content
record StolenCopy(
        StolenColumns columns, List<StolenRow> rows, Map<UUID, byte[]> files, StolenValues values) {

    private static final String APP = "docvault";

    private static final String DATABASES =
            "SELECT datname FROM pg_database WHERE datallowconn ORDER BY 1";

    /** The server keeps them outside of each database. */
    private static final String PASSWORDS =
            "SELECT coalesce(string_agg(rolpassword, ' '), '') FROM pg_authid";

    static StolenCopy of(Containers stack, List<UUID> vaults) throws IOException {
        StolenValues values = new StolenValues();
        List<byte[]> secrets = ServerSecrets.of(Stack.path(""), stack.project());
        secrets.forEach(values::add);
        values.add(Docker.ask(stack.postgres(), PASSWORDS));
        List<StolenRow> ofTheApp = List.of();
        int count = 0;
        for (String database : Docker.ask(stack.postgres(), DATABASES).lines().toList()) {
            List<StolenRow> rows = StolenRow.of(stack.postgres(), database);
            rows.forEach(row -> row.cells().values().forEach(values::add));
            count += rows.size();
            if (database.equals(APP)) {
                ofTheApp = rows;
            }
        }
        StolenFiles files = StolenFiles.of(stack.project(), filesOf(vaults, ofTheApp));
        files.others().forEach(values::add);
        Measured.note(
                "stolen copy: %d files and settings of the server, %d rows, %d locked files, %d other files, %d values"
                        .formatted(
                                secrets.size(),
                                count,
                                files.locked().size(),
                                files.others().size(),
                                values.count()));
        return new StolenCopy(StolenColumns.ofTheList(), ofTheApp, files.locked(), values);
    }

    private static List<UUID> filesOf(List<UUID> vaults, List<StolenRow> rows) {
        List<UUID> names = new ArrayList<>();
        for (StolenRow row : rows) {
            if (row.table().equals(LockedRecords.FILES) && vaults.contains(row.id("vault_id"))) {
                names.add(row.id("object_name"));
            }
        }
        return names;
    }

    @Override
    public String toString() {
        return "StolenCopy[" + rows.size() + ", " + files.size() + ", " + values.count() + "]";
    }
}
