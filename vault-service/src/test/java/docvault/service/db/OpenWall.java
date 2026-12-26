package docvault.service.db;

import java.sql.SQLException;

/**
 * Takes away the wall of the database around the vaults, until it is closed. Then the service sees
 * and changes the vault of each user, so only the filter of a DAO is left.
 */
public final class OpenWall implements AutoCloseable {

    private OpenWall() {}

    public static OpenWall open() throws SQLException {
        TestSql.run(
                TestDatabase.Role.MIGRATE,
                "CREATE POLICY test_open ON vault.vault FOR ALL TO docvault_app"
                        + " USING (true) WITH CHECK (true)");
        return new OpenWall();
    }

    @Override
    public void close() throws SQLException {
        TestSql.run(TestDatabase.Role.MIGRATE, "DROP POLICY test_open ON vault.vault");
    }
}
