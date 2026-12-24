package docvault.sandbox.fake;

import docvault.sandbox.EndKind;
import docvault.sandbox.GatewayReport;
import docvault.sandbox.UnitEnd;
import docvault.sandbox.UnitStartException;

import java.util.Optional;

/** The plan for one unit. A run without an end works until somebody stops it. */
public record FakeRun(
        Optional<UnitStartException.Code> startError,
        Optional<UnitEnd> end,
        Optional<GatewayReport> report) {

    private static final GatewayReport NO_CALLS = new GatewayReport(0, 0, 0, 0, true);

    public static FakeRun exits(int exitCode) {
        return endsWith(UnitEnd.exited(exitCode, 0));
    }

    /** For example {@link EndKind#OUT_OF_MEMORY}. */
    public static FakeRun endsWith(UnitEnd end) {
        return new FakeRun(Optional.empty(), Optional.of(end), Optional.of(NO_CALLS));
    }

    public static FakeRun runsOn() {
        return new FakeRun(Optional.empty(), Optional.empty(), Optional.of(NO_CALLS));
    }

    public static FakeRun doesNotStart(UnitStartException.Code code) {
        return new FakeRun(Optional.of(code), Optional.empty(), Optional.empty());
    }

    /** The same run with another report, or with none that can be read. */
    public FakeRun withReport(Optional<GatewayReport> other) {
        return new FakeRun(startError, end, other);
    }
}
