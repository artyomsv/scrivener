package docvault.fakeai;

import java.util.List;
import java.util.Map;

/**
 * A request as it arrived. The names of the headers are in lower case. The value of the header
 * "authorization" is hidden when it is not the TEST- key, because the log of a test is public.
 */
public record SeenRequest(
        String method, String target, Map<String, List<String>> headers, String body) {

    /** Without a query string, because chat completions have none. */
    boolean isChatCompletion(String path) {
        return method.equals("POST") && target.equals(path);
    }
}
