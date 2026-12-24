package docvault.sandbox.fake;

import docvault.sandbox.Resources;
import docvault.sandbox.SandboxKind;
import docvault.sandbox.SandboxRuntime;
import docvault.sandbox.UnitRef;
import docvault.sandbox.UnitSecrets;
import docvault.sandbox.UnitSpec;
import docvault.sandbox.UnitStartException;
import docvault.sandbox.contract.ArmUnderTest;
import docvault.sandbox.contract.Behaviour;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Connects the fake arm with the contract test. */
final class FakeArm implements ArmUnderTest {

    private static final Resources SMALL = new Resources(1, 1, 1, 1, 1);

    private final FakeHost host;

    FakeArm(FakeHost host) {
        this.host = host;
    }

    static UnitSpec specOf(UnitRef unit) {
        return new UnitSpec(
                unit,
                SandboxKind.A,
                "TEST-docproc",
                "TEST-gateway",
                SMALL,
                SMALL,
                Optional.empty(),
                List.of(),
                Duration.ofMinutes(1),
                "TEST-certificate");
    }

    static UnitSecrets secrets() {
        return new UnitSecrets(
                "TEST-token".toCharArray(), new byte[] {1}, "TEST-password".toCharArray());
    }

    @Override
    public SandboxRuntime newRuntime() {
        return new FakeSandboxRuntime(host);
    }

    @Override
    public UnitSpec spec(UnitRef unit, Behaviour behaviour) {
        host.plan(unit, runFor(behaviour));
        return specOf(unit);
    }

    @Override
    public UnitSecrets newSecrets() {
        return secrets();
    }

    @Override
    public Set<String> partsOf(UnitRef unit) {
        return host.partsOf(unit);
    }

    @Override
    public Duration patience() {
        return Duration.ofSeconds(2);
    }

    private static FakeRun runFor(Behaviour behaviour) {
        return switch (behaviour) {
            case ENDS_WELL -> FakeRun.exits(0);
            case CRASHES -> FakeRun.exits(1);
            case RUNS_ON -> FakeRun.runsOn();
            case DOES_NOT_START -> FakeRun.doesNotStart(UnitStartException.Code.GATEWAY);
        };
    }
}
