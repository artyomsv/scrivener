package docvault.service.session;

import docvault.service.ops.InstanceLockLost;

/** The places for open vaults are few, and all tests of one service share them. */
public final class TestPlaces {

    private TestPlaces() {}

    /** Closes all vaults, so the next test finds a place. The session rows stay. */
    public static void free(OpenVaults vaults) {
        vaults.instanceLockLost(new InstanceLockLost());
    }
}
