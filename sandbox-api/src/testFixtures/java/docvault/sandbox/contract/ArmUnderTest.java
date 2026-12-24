package docvault.sandbox.contract;

import docvault.sandbox.SandboxRuntime;
import docvault.sandbox.UnitRef;
import docvault.sandbox.UnitSecrets;
import docvault.sandbox.UnitSpec;

import java.time.Duration;
import java.util.Set;

/** What an arm gives to the contract test. */
public interface ArmUnderTest {

    /** A new object for the same host, as after a restart of the runner. */
    SandboxRuntime newRuntime();

    /** The settings of a unit whose sandbox behaves like this. */
    UnitSpec spec(UnitRef unit, Behaviour behaviour);

    /** New secrets with made-up values. */
    UnitSecrets newSecrets();

    /**
     * The names of everything that exists of this unit on the host. The arm looks at the host
     * itself and does not ask its runtime, because the runtime could hide a rest.
     */
    Set<String> partsOf(UnitRef unit);

    /** A good arm needs less time than this to notice an end, a stop or a deadline. */
    Duration patience();
}
