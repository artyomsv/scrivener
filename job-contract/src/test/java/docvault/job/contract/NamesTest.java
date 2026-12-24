package docvault.job.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.stream.Stream;

/** The names are those of README, section 10. A missing or extra name makes a test red. */
class NamesTest {

    private static String readme;

    @BeforeAll
    static void readTheSpecification() throws IOException {
        readme = SpecTable.read("README.md");
    }

    @Test
    void theJobTypesAreThoseOfTheSpecification() {
        assertEquals(
                firstCodes("### 10.1 Job types", "| Type |"),
                Stream.of(JobType.values()).map(JobType::name).toList());
    }

    @Test
    void theJobStatesAreThoseOfTheSpecification() {
        assertEquals(
                firstCodes("### 10.2 Job states", "| State |"),
                Stream.of(JobState.values()).map(JobState::name).toList());
    }

    @Test
    void theFailureCodesAndTheirReactionsAreThoseOfTheSpecification() {
        List<List<String>> expected =
                SpecTable.rows(readme, "### 10.3 Failure codes of jobs", "| Code |").stream()
                        .map(row -> List.of(SpecTable.codes(row.getFirst()).getFirst(), row.get(1)))
                        .toList();

        assertEquals(
                expected,
                Stream.of(FailureCode.values())
                        .map(code -> List.of(code.code(), reaction(code)))
                        .toList());
    }

    @Test
    void theNormalEndsAreThoseOfTheSpecification() {
        String line =
                readme.lines()
                        .filter(text -> text.startsWith("End codes of an attempt:"))
                        .findFirst()
                        .orElseThrow();

        assertEquals(
                SpecTable.codes(line), Stream.of(NormalEnd.values()).map(NormalEnd::code).toList());
    }

    private static List<String> firstCodes(String heading, String header) {
        return SpecTable.rows(readme, heading, header).stream()
                .map(row -> SpecTable.codes(row.getFirst()).getFirst())
                .toList();
    }

    private static String reaction(FailureCode code) {
        if (code.isTriedAgain()) {
            return "yes";
        }
        return code.raisesAlarm() ? "no, alarm" : "no";
    }
}
