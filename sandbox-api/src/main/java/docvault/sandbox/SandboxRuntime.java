package docvault.sandbox;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/** One arm: it starts, watches and destroys units. */
public interface SandboxRuntime {

    /**
     * Checks that this host or cluster can hold units.
     *
     * @throws HostNotFitException if it cannot
     */
    void checkHost();

    /**
     * Returns when the gateway listens, the walls are proven and the sandbox runs. Destroys the
     * rest on error. Clears the secrets, also on error.
     */
    UnitRef start(UnitSpec spec, UnitSecrets secrets) throws UnitStartException;

    /**
     * Waits for the end of the sandbox. Returns at the latest at the deadline or when stop is set.
     * A unit that is gone gives {@link EndKind#LOST}. An interrupt of the thread counts as stop.
     */
    UnitEnd await(UnitRef unit, Duration max, StopSignal stop);

    /** Counters of the gateway. Empty if they cannot be read, or if the unit is gone. */
    Optional<GatewayReport> gatewayReport(UnitRef unit);

    /** Can be repeated. No error if the unit is gone. */
    void destroy(UnitRef unit);

    /** All units with our label, also incomplete ones. */
    List<UnitRef> discover();
}
