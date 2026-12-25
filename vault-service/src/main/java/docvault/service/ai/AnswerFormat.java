package docvault.service.ai;

/** If the endpoint can enforce a schema, or only the prompt asks for it. */
public enum AnswerFormat {
    JSON_SCHEMA,
    PROMPT_ONLY
}
