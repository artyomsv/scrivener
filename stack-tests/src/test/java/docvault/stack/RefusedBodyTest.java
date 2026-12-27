package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** TRIAL: how often does the answer to a refused body get lost behind "web"? */
@Tag("search")
@Order(0)
@Covers("NFR-24")
class RefusedBodyTest {

    private static final int TRIES = 200;

    @ParameterizedTest
    @ValueSource(longs = {1_100_000, 5_000_000, 50_000_000})
    void aBodyOverTheLimitOfJson(long size) throws Exception {
        count(
                "413 file_too_large",
                "/api/uploads",
                size,
                List.of(
                        "X-Docvault-Request: 1",
                        "Origin: " + Stack.APP,
                        "Content-Type: application/json"));
    }

    @ParameterizedTest
    @ValueSource(longs = {1_100_000, 5_000_000, 50_000_000})
    void aBodyFromAnotherOrigin(long size) throws Exception {
        count(
                "403 origin_refused",
                "/api/public-config",
                size,
                List.of(
                        "X-Docvault-Request: 1",
                        "Origin: https://canary.localhost",
                        "Content-Type: application/octet-stream"));
    }

    private static void count(String expected, String path, long size, List<String> headers)
            throws Exception {
        Map<String, Integer> answers = new TreeMap<>();
        long most = 0;
        long least = Long.MAX_VALUE;
        for (int i = 0; i < TRIES; i++) {
            // "web" permits 50 requests of open paths in a second.
            Thread.sleep(20);
            LargeBody.Answer answer = LargeBody.send(path, size, headers);
            answers.merge(answer.summary(), 1, Integer::sum);
            most = Math.max(most, answer.sent());
            least = Math.min(least, answer.sent());
        }
        System.out.println(
                "TRIAL " + path + " " + size + " " + answers + " sent " + least + ".." + most);
        assertEquals(Map.of(expected, TRIES), answers, "sent " + least + ".." + most);
    }
}
