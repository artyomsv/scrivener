package docvault.job.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

class SandboxCodesTest {

    @Test
    void eachTypeMaySendExactlyTheCodesOfTheSpecification() throws IOException {
        Map<String, Set<String>> actual = new TreeMap<>();
        for (JobType type : JobType.values()) {
            actual.put(
                    type.name(),
                    SandboxCodes.permittedFor(type).stream()
                            .map(FailureCode::code)
                            .collect(Collectors.toCollection(TreeSet::new)));
        }

        assertEquals(codesOfTheSpecification(), actual);
    }

    @ParameterizedTest
    @EnumSource
    void noSandboxSaysThatTheVaultIsFull(JobType type) {
        assertFalse(SandboxCodes.permittedFor(type).contains(FailureCode.VAULT_FULL));
    }

    @Test
    void nobodyCanAddACode() {
        Set<FailureCode> codes = SandboxCodes.permittedFor(JobType.SCAN);

        assertThrows(UnsupportedOperationException.class, () -> codes.add(FailureCode.VAULT_FULL));
    }

    private static Map<String, Set<String>> codesOfTheSpecification() throws IOException {
        List<List<String>> rows =
                SpecTable.rows(
                        SpecTable.read("04-jobs-and-sandbox.md"),
                        "### 8.4 `POST /job/v1/result`",
                        "| Type |");
        assertEquals("all", rows.getFirst().getFirst());
        List<String> forAll = SpecTable.codes(rows.getFirst().get(1));
        Map<String, Set<String>> result = new TreeMap<>();
        List<String> before = List.of();
        for (List<String> row : rows.subList(1, rows.size())) {
            List<String> codes = new ArrayList<>(SpecTable.codes(row.get(1)));
            if (row.get(1).startsWith("the same")) {
                codes.addAll(before);
            }
            before = List.copyOf(codes);
            codes.addAll(forAll);
            for (String type : SpecTable.codes(row.getFirst())) {
                result.put(type, new TreeSet<>(codes));
            }
        }
        return result;
    }
}
