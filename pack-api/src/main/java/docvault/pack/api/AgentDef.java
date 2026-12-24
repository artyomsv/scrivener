package docvault.pack.api;

import java.util.List;

/** What the analyst must know for a year. */
public record AgentDef(
        String instructionsVersion, String instructions, List<String> jurisdictions) {

    public AgentDef {
        Rules.text(instructionsVersion, "instructionsVersion");
        Rules.text(instructions, "instructions");
        jurisdictions = Rules.texts(jurisdictions, "jurisdictions");
    }
}
