package docvault.service.db;

/** The two switches of one table. Without "forced", the owner of the table sees each row. */
public record RowSecurity(boolean enabled, boolean forced) {}
