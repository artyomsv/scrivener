package docvault.pack.api;

/** How to read the values of one document type. */
public record ExtractionDef(
        String instructionsVersion,
        String instructions,
        String answerSchemaJson,
        boolean usePageImages) {

    public ExtractionDef {
        Rules.text(instructionsVersion, "instructionsVersion");
        Rules.text(instructions, "instructions");
        Rules.text(answerSchemaJson, "answerSchemaJson");
    }
}
