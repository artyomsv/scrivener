package docvault.service.ops;

/**
 * This instance has lost the instance lock, so another one can work soon (docs/spec/09, section
 * 13). Who holds open vaults observes this event and drops all of them before the method ends.
 */
public record InstanceLockLost() {}
