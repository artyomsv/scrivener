package docvault.service.corpus;

/** What an editor did (docs/spec/02, section 6.12). */
public enum CorpusAction {
    SOURCE_ADDED,
    VERSION_ADDED,
    FILE_STORED,
    APPROVED,
    REPLACED,
    WITHDRAWN
}
