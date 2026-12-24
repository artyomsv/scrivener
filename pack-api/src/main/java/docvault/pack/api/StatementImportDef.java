package docvault.pack.api;

import java.util.List;
import java.util.Map;

/** How to read a statement that a machine can read. */
public record StatementImportDef(
        String schemaName, List<String> schemaVersions, Map<String, String> fieldMapping) {

    public StatementImportDef {
        Rules.text(schemaName, "schemaName");
        schemaVersions = Rules.texts(schemaVersions, "schemaVersions");
        fieldMapping = Map.copyOf(fieldMapping);
        fieldMapping.forEach((from, to) -> {
            Rules.text(from, "fieldMapping");
            Rules.text(to, "fieldMapping");
        });
    }
}
