package docvault.service.db;

import docvault.service.db.Catalog.Table;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Compares the switches and the policies of each table with part 02, sections 3 and 7. */
final class RowRules {

    private static final Pattern KNOWN_ACCESS = Pattern.compile("(?:[VU](?:\\+W)?)|[PS]");

    /** All tables of these schemas hold rows of a user (part 02, section 16.2). */
    private static final Pattern USER_SCHEMA = Pattern.compile("(?:vault|session|audit)\\..+");

    private static final String MAY_ACCESS = "vault.may_access(vault_id)";
    private static final String IS_USER = " = current_setting('docvault.sub'::text, true))";

    /** The access of audit.access_log: its owner is a random ID, and nobody changes a line. */
    private static final String LOG_ACCESS = "U by `LogUserId`, insert only";

    private static final String IS_LOG_USER =
            "(log_user_id = ( SELECT u.log_user_id FROM vault.app_user u WHERE (u.sub"
                    + IS_USER
                    + "))";

    /** Part 02, section 7.3: the clean-up role reaches only lines older than L70. */
    private static final List<String> LOG_POLICIES =
            List.of(
                    "user_read PERMISSIVE SELECT {docvault_app} USING " + IS_LOG_USER + " CHECK -",
                    "user_add PERMISSIVE INSERT {docvault_app} USING - CHECK " + IS_LOG_USER,
                    "old_rows PERMISSIVE ALL {docvault_logclean}"
                            + " USING (at < (now() - '1 year'::interval)) CHECK -");

    private RowRules() {}

    /**
     * @param access the access code of each table, for example V+W
     * @param vaultOnInsert the tables with a user and a vault, which check both for a new row
     */
    static List<String> faults(
            List<Table> tables, Map<String, String> access, Set<String> vaultOnInsert) {
        List<String> faults = new ArrayList<>();
        for (Table table : tables) {
            String name = table.name();
            if (!table.owner().equals("docvault_migrate")) {
                faults.add(name + " belongs to " + table.owner());
            }
            String code = access.get(name);
            if (code == null) {
                faults.add(name + " is not in README, section 7");
            } else if (!KNOWN_ACCESS.matcher(code).matches() && !code.equals(LOG_ACCESS)) {
                faults.add(name + " has an access that this test does not know: " + code);
            } else if (code.startsWith("V") || code.startsWith("U")) {
                compare(table, code, vaultOnInsert.contains(name), faults);
            } else if (USER_SCHEMA.matcher(name).matches()) {
                faults.add(name + " has the access " + code + " in a schema of users");
            }
        }
        return faults;
    }

    private static void compare(
            Table table, String code, boolean vaultOnInsert, List<String> faults) {
        if (!table.enabled()) {
            faults.add(table.name() + " has no ENABLE ROW LEVEL SECURITY");
        }
        if (!table.forced()) {
            faults.add(table.name() + " has no FORCE ROW LEVEL SECURITY");
        }
        List<String> expected =
                code.equals(LOG_ACCESS)
                        ? LOG_POLICIES
                        : policies(table.name(), code, vaultOnInsert);
        for (String policy : expected) {
            if (!table.policies().contains(policy)) {
                faults.add(table.name() + " does not have the policy " + policy);
            }
        }
        for (String policy : table.policies()) {
            if (!expected.contains(policy)) {
                faults.add(table.name() + " has the wrong policy " + policy);
            }
        }
    }

    private static List<String> policies(String table, String code, boolean vaultOnInsert) {
        String rule = code.startsWith("V") ? MAY_ACCESS : "(sub" + IS_USER;
        if (table.equals("vault.vault")) {
            rule = "(owner_sub" + IS_USER;
        }
        List<String> policies = new ArrayList<>();
        policies.add(
                "user_rows PERMISSIVE ALL {docvault_app} USING %s CHECK %s".formatted(rule, rule));
        if (code.endsWith("+W")) {
            policies.add("worker_rows PERMISSIVE ALL {docvault_worker} USING true CHECK true");
        }
        if (vaultOnInsert) {
            // An account can end before it has a vault.
            String own =
                    table.equals("vault.deletion_task")
                            ? "((vault_id IS NULL) OR " + MAY_ACCESS + ")"
                            : MAY_ACCESS;
            policies.add("own_vault RESTRICTIVE INSERT {docvault_app} USING - CHECK " + own);
        }
        return policies;
    }
}
