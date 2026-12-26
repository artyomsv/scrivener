package docvault.service.db;

/**
 * A user for work without a request. Only OpenVault, SessionOwner and DeletionTask implement it
 * (docs/spec/02, section 4). T-ARC-07 looks for others.
 */
public interface KnownUser {

    String sub();
}
