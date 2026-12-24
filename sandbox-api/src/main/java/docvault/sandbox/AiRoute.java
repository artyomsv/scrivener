package docvault.sandbox;

import docvault.job.contract.ToolSet;

/** The one AI provider and model that a gateway may call, and how much. It holds no key. */
public record AiRoute(
        String providerId,
        String origin,
        String path,
        String authKind,
        String model,
        ToolSet tools,
        int maxCalls,
        long maxInputTokens,
        long maxOutputTokens,
        int maxOutputTokensPerCall) {}
