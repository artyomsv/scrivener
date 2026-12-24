package docvault.pack.api;

/** How to find the documents in one file. */
public record SplitDef(String instructionsVersion, String instructions) {

    public SplitDef {
        Rules.text(instructionsVersion, "instructionsVersion");
        Rules.text(instructions, "instructions");
    }
}
