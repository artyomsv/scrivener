package docvault.service.db;

import docvault.service.db.MigratedDatabase.Question;
import docvault.service.db.TestDatabase.Role;
import java.sql.SQLException;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Plants a right in the shared database, and puts back exactly what was there. A fixed REVOKE would
 * also take a right that a migration gave by mistake, and then no later test finds it.
 */
final class TableRights {

    /** The owner has all rights by itself. */
    private static final String RIGHTS =
            """
            SELECT x.privilege_type || r.columns || format(' ON %I.%I', n.nspname, c.relname),
                   coalesce(quote_ident(pg_get_userbyid(nullif(x.grantee, 0))), 'PUBLIC'),
                   CASE WHEN x.is_grantable THEN ' WITH GRANT OPTION' ELSE '' END
              FROM (SELECT oid, '' AS columns, relacl AS acl FROM pg_class
                    UNION ALL
                    SELECT attrelid, format(' (%I)', attname), attacl
                      FROM pg_attribute WHERE NOT attisdropped) r
              JOIN pg_class c ON c.oid = r.oid
              JOIN pg_namespace n ON n.oid = c.relnamespace
             CROSS JOIN LATERAL aclexplode(r.acl) x
             WHERE c.relkind IN ('r', 'p', 'v', 'm', 'f') AND x.grantee <> c.relowner
               AND n.nspname !~ '^(pg_|information_schema$)'
             ORDER BY 1, 2
            """;

    /** For example "SELECT (id) ON vault.vault" for docvault_worker. */
    record Right(String text, String role, String option) {}

    private TableRights() {}

    /**
     * The answer while the rights are changed. The question can log in as each role, so the change
     * is not only in one open transaction.
     */
    static <T> T whileChanged(String change, Question<T> question) throws SQLException {
        Set<Right> before = all();
        TestSql.run(Role.MIGRATE, change);
        try {
            return question.ask();
        } finally {
            putBack(before);
        }
    }

    static Set<Right> all() throws SQLException {
        Set<Right> rights = new LinkedHashSet<>();
        TestSql.rows(Role.MIGRATE, RIGHTS)
                .forEach(row -> rights.add(new Right(row.get(0), row.get(1), row.get(2))));
        return rights;
    }

    private static void putBack(Set<Right> before) throws SQLException {
        for (Right right : all()) {
            if (!before.contains(right)) {
                TestSql.run(
                        Role.MIGRATE, "REVOKE %s FROM %s".formatted(right.text(), right.role()));
            }
        }
        // To take a right on a table also takes the same right on its columns, so it asks again.
        Set<Right> left = all();
        for (Right right : before) {
            if (!left.contains(right)) {
                TestSql.run(
                        Role.MIGRATE,
                        "GRANT %s TO %s%s".formatted(right.text(), right.role(), right.option()));
            }
        }
        if (!all().equals(before)) {
            throw new IllegalStateException("The rights are not the same as before");
        }
    }
}
