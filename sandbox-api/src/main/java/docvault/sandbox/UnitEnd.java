package docvault.sandbox;

import java.util.OptionalInt;

/**
 * How the sandbox ended. The exit code is there only for {@link EndKind#EXITED}. The memory is 0 if
 * nobody could read it.
 */
public record UnitEnd(EndKind kind, OptionalInt exitCode, long peakMemoryBytes) {

    public UnitEnd {
        if (exitCode.isPresent() != (kind == EndKind.EXITED)) {
            throw new IllegalArgumentException("Exactly the end EXITED has an exit code");
        }
    }

    public static UnitEnd exited(int exitCode, long peakMemoryBytes) {
        return new UnitEnd(EndKind.EXITED, OptionalInt.of(exitCode), peakMemoryBytes);
    }

    public static UnitEnd without(EndKind kind, long peakMemoryBytes) {
        return new UnitEnd(kind, OptionalInt.empty(), peakMemoryBytes);
    }
}
