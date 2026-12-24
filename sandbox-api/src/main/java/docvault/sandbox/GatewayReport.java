package docvault.sandbox;

/** What the gateway counted. If it is not complete, the full reservation is charged. */
public record GatewayReport(
        int calls, long inputTokens, long outputTokens, int refused, boolean complete) {}
