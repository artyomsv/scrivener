package docvault.service.db;

/**
 * What a role of the service can do, also after a change to another role of which it is a member.
 *
 * @param role the name, for example docvault_app
 */
public record RoleRights(
        String role,
        boolean superuser,
        boolean bypassesRowSecurity,
        boolean memberOfMigrate,
        boolean ownsTable) {

    public boolean areTooStrong() {
        return superuser || bypassesRowSecurity || memberOfMigrate || ownsTable;
    }
}
