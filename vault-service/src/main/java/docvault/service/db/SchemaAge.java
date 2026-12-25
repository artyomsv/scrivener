package docvault.service.db;

/**
 * The newest migration of the database, and the oldest schema whose version of the app still works
 * on it. The database says 0 when it does not know the second number.
 */
public record SchemaAge(String version, int oldestApp) {}
