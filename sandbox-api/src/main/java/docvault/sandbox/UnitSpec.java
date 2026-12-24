package docvault.sandbox;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/** The settings of a unit. None of them is secret. */
public record UnitSpec(
        UnitRef ref,
        SandboxKind kind,
        String sandboxImage,
        String gatewayImage,
        Resources sandbox,
        Resources gateway,
        Optional<AiRoute> ai,
        List<ProbeTarget> forbidden,
        Duration maxRun,
        String gatewayCertificate) {

    public UnitSpec {
        if (ai.isPresent() != (kind == SandboxKind.B)) {
            throw new IllegalArgumentException("Exactly the units of kind B have an AI route");
        }
        forbidden = List.copyOf(forbidden);
    }
}
