package docvault.job.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** The tool definitions are the ones of part 06, sections 8.2 to 8.6, in the same order. */
class ToolsFileTest {

    private static final Pattern BLOCK = Pattern.compile("(?s)```json\\R(.*?)```");

    @Test
    void theDefinitionsAreThoseOfTheSpecification() throws IOException {
        List<JsonNode> specified = new ArrayList<>();
        BLOCK.matcher(SpecTable.read("06-ai-analyst.md"))
                .results()
                .map(block -> block.group(1))
                .filter(text -> text.contains("\"parameters\""))
                .map(ContractFiles::json)
                .forEach(specified::add);
        List<JsonNode> written = new ArrayList<>();
        ContractFiles.schemaText("tools.json").forEach(written::add);

        assertEquals(5, specified.size());
        assertEquals(specified, written);
    }
}
