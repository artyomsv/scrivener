package docvault.service.storage;

/**
 * What the database remembers about the deletion of files without a row.
 *
 * @param isStopped true until a person has looked
 * @param permitted so many files without a row a person has seen and permitted, or 0
 */
public record GarbageState(boolean isStopped, int permitted) {}
