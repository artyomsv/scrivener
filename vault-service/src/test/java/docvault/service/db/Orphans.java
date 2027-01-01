package docvault.service.db;

import docvault.service.storage.ObjectName;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * One question after each kind of deletion (docs/spec/02, section 16.2): is there a data key
 * without its record, a locked record without a data key, a file without a row, or a row that
 * points to a deleted one? The tables come from the catalogue of PostgreSQL, so a new table is in
 * the question without a change here.
 *
 * <p>An ID in a column is a pointer. A foreign key guards it, or its name says to which table it
 * points ("document_id"), or it has a rule below. Else the answer says that it has none, so nobody
 * forgets a new column.
 *
 * <p>Limit: it knows locked records only from the column "locked_content", and pointers only from
 * the types UUID and UUID[]. It does not see an ID in a text, in JSON or in locked content. The
 * change that adds "locked_result_secret" to the jobs also adds this column here.
 */
public final class Orphans {

    /** Asks a whole database, or only the rows of one user. Each row of an answer is one text. */
    public interface Database {
        List<String> ask(String sql) throws Exception;
    }

    private record Column(String schema, String table, String name, boolean isGuarded) {

        String place() {
            return schema + "." + table;
        }

        String full() {
            return place() + "." + name;
        }
    }

    /** The names of tables and columns that the asker may read. */
    private static final String COLUMNS =
            """
            SELECT concat_ws(' ', n.nspname, c.relname, a.attname,
                             EXISTS (SELECT 1 FROM pg_constraint f
                                      WHERE f.contype = 'f' AND f.conrelid = c.oid
                                        AND a.attnum = ANY (f.conkey)))
              FROM pg_class c
              JOIN pg_namespace n ON n.oid = c.relnamespace
              JOIN pg_attribute a ON a.attrelid = c.oid AND a.attnum > 0 AND NOT a.attisdropped
             WHERE c.relkind IN ('r', 'p') AND NOT c.relispartition
               AND n.nspname <> 'information_schema' AND NOT starts_with(n.nspname, 'pg_')
               AND (a.attname = 'locked_content'
                    OR a.atttypid IN ('uuid'::regtype, 'uuid[]'::regtype))
               AND has_schema_privilege(n.oid, 'USAGE')
               AND has_column_privilege(c.oid, a.attnum, 'SELECT')
             ORDER BY 1
            """;

    /** Pointers whose table is in another column of the same row. */
    private static final Map<String, String> TYPES =
            Map.of(
                    "vault.data_key.record_id", "record_type",
                    "vault.stored_object.owner_id", "owner_type");

    /**
     * Only a stored file has a data key and an owner. One on its way or one that goes can be alone
     * for a while: ObjectPurge and the deletion task look after it (docs/spec/02, section 14.2).
     */
    private static final Map<String, String> ONLY =
            Map.of("vault.stored_object", " AND %s.state = 'STORED'");

    /** IDs that may name something that is gone, each with its reason. */
    static final Map<String, String> EXCEPTIONS =
            Map.ofEntries(
                    Map.entry(
                            "audit.access_log.log_user_id",
                            "the lines stay after the account, without a link to the person"),
                    Map.entry("audit.access_log.record_id", "the history of a deleted record"),
                    Map.entry("audit.access_log.session_id", "the history of an ended session"),
                    Map.entry("corpus.corpus_release.bundle_object", "a file, not a row"),
                    Map.entry(
                            "corpus.corpus_release.version_ids",
                            "public sources, and no deletion of a person takes one"),
                    Map.entry("corpus.source_version.file_object", "a file, not a row"),
                    Map.entry("corpus.source_version.text_object", "a file, not a row"),
                    Map.entry("ops.unknown_object.object_name", "a file that has no row"),
                    Map.entry("session.unlock_check.method_id", "a check ends after minutes"),
                    Map.entry("vault.app_user.log_user_id", "a random name for the access log"),
                    Map.entry("vault.deletion_task.target_id", "the task outlives its record"),
                    Map.entry("vault.deletion_task.vault_id", "the task outlives the vault"),
                    Map.entry(
                            "vault.idempotency_key.record_id",
                            "the answer to a repeated request, for one day"),
                    Map.entry("vault.key_change.cursor_key", "a place in the order of the IDs"),
                    Map.entry("vault.stored_object.object_name", "a file: see the other question"));

    private final Database database;
    private final List<Column> columns;
    private final List<String> found = new ArrayList<>();

    private Orphans(Database database) throws Exception {
        this.database = database;
        this.columns =
                database.ask(COLUMNS).stream()
                        .map(line -> line.split(" "))
                        .map(word -> new Column(word[0], word[1], word[2], word[3].equals("t")))
                        .toList();
    }

    /** Empty when all is well. Else one text for each orphan, without an ID. */
    public static List<String> in(Database database) throws Exception {
        Orphans question = new Orphans(database);
        for (Column column : question.columns) {
            question.look(column);
        }
        return List.copyOf(question.found);
    }

    /** For the rows of one user: the question goes through their transaction. */
    public static List<String> ask(Tx tx, String sql) {
        return tx.list(sql, Binder.NONE, row -> row.getString(1));
    }

    /**
     * The same for the storage.
     *
     * @param files the names of all files of this database
     */
    public static List<String> inStorage(Database database, Collection<ObjectName> files)
            throws Exception {
        Set<String> named = Set.copyOf(database.ask("SELECT object_name FROM vault.stored_object"));
        Set<String> stored = files.stream().map(ObjectName::toString).collect(Collectors.toSet());
        Stream<String> withoutRow =
                stored.stream()
                        .filter(name -> !named.contains(name))
                        .map(name -> "a file without a row");
        Stream<String> withoutFile =
                database
                        .ask(
                                "SELECT object_name FROM vault.stored_object"
                                        + " WHERE state = 'STORED'")
                        .stream()
                        .filter(name -> !stored.contains(name))
                        .map(name -> "a stored row without its file");
        return Stream.concat(withoutRow, withoutFile).toList();
    }

    /** Exceptions for a column that is not there, or that a foreign key guards by now. */
    static Set<String> exceptionsWithoutUse(Database database) throws Exception {
        Set<String> left = new TreeSet<>(EXCEPTIONS.keySet());
        new Orphans(database)
                .columns.stream()
                        .filter(column -> !column.isGuarded())
                        .map(Column::full)
                        .forEach(left::remove);
        return left;
    }

    private void look(Column column) throws Exception {
        boolean isFile = column.full().equals("vault.stored_object.id");
        if (isFile || column.name().equals("locked_content")) {
            askForKey(column.place(), column.table());
        } else if (!column.isGuarded() && !column.name().equals("id")) {
            lookAtPointer(column);
        }
    }

    private void lookAtPointer(Column column) throws Exception {
        String type = TYPES.get(column.full());
        if (type != null) {
            String types = "SELECT DISTINCT " + type + " FROM " + column.place() + " ORDER BY 1";
            for (String table : database.ask(types)) {
                String rows = "p." + type + " = '" + table + "'" + only(column.place(), "p");
                askForTarget(column, table, rows);
            }
        } else if (!EXCEPTIONS.containsKey(column.full())) {
            String table = column.name().replaceFirst("_id$", "");
            if (table.equals(column.name()) || !hasId(column.schema() + "." + table)) {
                found.add(column.full() + " has no rule");
            } else {
                askForTarget(column, table, "p." + column.name() + " IS NOT NULL");
            }
        }
    }

    /** A pointer with a vault stays in its vault. */
    private void askForTarget(Column pointer, String table, String rows) throws Exception {
        String target = pointer.schema() + "." + table;
        if (!hasId(target)) {
            found.add(pointer.full() + " names the table " + target + ", which is not there");
            return;
        }
        boolean isInVault = has(pointer.place(), "vault_id") && !vaultOf(target).isEmpty();
        String sameVault = isInVault ? " AND r." + vaultOf(target) + " = p.vault_id" : "";
        add(
                pointer.full() + " points to no " + target,
                "FROM %s p WHERE %s AND NOT EXISTS (SELECT 1 FROM %s r WHERE r.%s = p.%s%s%s)"
                        .formatted(
                                pointer.place(),
                                rows,
                                target,
                                idOf(target),
                                pointer.name(),
                                sameVault,
                                only(target, "r")));
    }

    /** A record whose content is not written yet has no data key. */
    private void askForKey(String place, String type) throws Exception {
        String content = has(place, "locked_content") ? "r.locked_content IS NOT NULL" : "true";
        add(
                place + " has a row without a data key",
                """
                FROM %s r WHERE %s%s AND NOT EXISTS
                  (SELECT 1 FROM vault.data_key k
                    WHERE k.vault_id = r.%s AND k.record_type = '%s' AND k.record_id = r.%s)
                """
                        .formatted(
                                place,
                                content,
                                only(place, "r"),
                                vaultOf(place),
                                type,
                                idOf(place)));
    }

    private void add(String problem, String rows) throws Exception {
        for (String count : database.ask("SELECT count(*) " + rows)) {
            if (!count.equals("0")) {
                found.add(problem + ": " + count);
            }
        }
    }

    private static String only(String place, String alias) {
        return ONLY.getOrDefault(place, "").formatted(alias);
    }

    private boolean hasId(String place) {
        return !idOf(place).isEmpty();
    }

    /** The index of a vault has no ID of its own, and its data key has the one of the vault. */
    private String idOf(String place) {
        return has(place, "id") ? "id" : vaultOf(place);
    }

    private String vaultOf(String place) {
        if (has(place, "vault_id")) {
            return "vault_id";
        }
        return place.equals("vault.vault") ? "id" : "";
    }

    private boolean has(String place, String name) {
        return columns.stream()
                .anyMatch(column -> column.place().equals(place) && column.name().equals(name));
    }
}
