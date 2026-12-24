package docvault.sandbox;

/**
 * A place that a unit must not reach. The address is an IP address: a name that does not resolve
 * would look blocked.
 */
public record ProbeTarget(String address, int port) {}
