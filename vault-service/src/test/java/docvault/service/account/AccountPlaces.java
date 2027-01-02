package docvault.service.account;

import docvault.service.db.AllRows;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.StoredRow;
import docvault.service.db.UserRows;
import docvault.service.storage.StoredVersions;
import docvault.service.storage.TestObjectStore;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Looks for one account in each place that can hold something of it: all tables, both buckets with
 * their old versions, and Keycloak.
 */
final class AccountPlaces {

    static final String FILES = TestObjectStore.WITH_VERSIONS;

    /** The lines stay for 12 months (L70), with the log ID and nothing else of the person. */
    static final Set<String> LOG = Set.of("audit.access_log");

    private static final String NAMES =
            """
            SELECT object_name::text FROM vault.stored_object ORDER BY 1
            """;

    /** What an account has in the database and in the storage, for a comparison. */
    record Content(List<StoredRow> rows, List<String> versions) {

        /** Empty when each row and each byte is the same. */
        String changes(Content now) {
            String files = versions.equals(now.versions()) ? "" : "the files changed";
            return Stream.of(StoredRow.changes(rows, now.rows()), files)
                    .filter(change -> !change.isEmpty())
                    .reduce("", (one, two) -> one + two + " ");
        }
    }

    private final OneConnection connection;
    private final TestObjectStore server;
    private final KeycloakAdmin keycloak;
    private final String sub;
    private final String vault;
    private final String log;

    /** The names of its files now. Later nothing says whose they were. */
    private final List<String> files;

    AccountPlaces(
            OneConnection connection, TestObjectStore server, KeycloakAdmin keycloak, String sub) {
        this.connection = connection;
        this.server = server;
        this.keycloak = keycloak;
        this.sub = sub;
        this.vault = texts("SELECT id::text FROM vault.vault").getFirst();
        this.log = texts("SELECT log_user_id::text FROM vault.app_user").getFirst();
        this.files = texts(NAMES).stream().map(name -> "o/" + name).toList();
    }

    String sub() {
        return sub;
    }

    List<String> files() {
        return files;
    }

    List<String> texts(String sql) {
        return connection.asUser(sub, tx -> tx.list(sql, Binder.NONE, row -> row.getString(1)));
    }

    /** Each table with a row that holds the user ID, the ID of the vault or the log ID. */
    Set<String> tables() throws IOException, InterruptedException {
        return UserRows.tablesWith(String.join("|", sub, vault, log));
    }

    /** The same without the log ID. So a line of the access log counts only with a link in it. */
    Set<String> linkedTables() throws IOException, InterruptedException {
        return UserRows.tablesWith(sub + "|" + vault);
    }

    /** All that the bucket of the files holds, whoever owns it and whatever its name is. */
    static List<String> bucket(TestObjectStore server) {
        return StoredVersions.in(server, FILES, "");
    }

    /** Each version and each delete mark of its files. */
    List<String> versions() {
        return files.stream()
                .flatMap(name -> StoredVersions.in(server, FILES, name).stream())
                .toList();
    }

    Content content() {
        return new Content(AllRows.of(connection, sub), versions());
    }

    boolean hasLogin() throws IOException, InterruptedException {
        return keycloak.hasPerson(sub);
    }

    int loginEvents() throws IOException, InterruptedException {
        return keycloak.eventsOf(sub);
    }

    /**
     * The entries of the delete list that name this account.
     *
     * @param name a part of their names, or an empty text for the whole bucket
     */
    List<JsonObject> entries(String name) {
        return StoredVersions.keys(server, TestObjectStore.CONTROL).stream()
                .filter(key -> key.contains(name))
                .map(this::entry)
                .filter(entry -> entry.contains(sub) || entry.contains(vault))
                .map(JsonObject::new)
                .toList();
    }

    private String entry(String key) {
        return server.admin()
                .getObjectAsBytes(request -> request.bucket(TestObjectStore.CONTROL).key(key))
                .asString(StandardCharsets.UTF_8);
    }
}
