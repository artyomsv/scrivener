package docvault.gateway;

import docvault.job.contract.ToolSet;

/** What the job of this unit permits in an AI request (docs/spec/04, section 7.1). */
record AiJob(String model, ToolSet tools, int maxOutputTokensPerCall) {}
