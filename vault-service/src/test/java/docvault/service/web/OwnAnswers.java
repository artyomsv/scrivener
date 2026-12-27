package docvault.service.web;

import static docvault.service.web.IsolationUsers.withoutRequestId;

import io.vertx.core.json.JsonObject;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Two answers for the same user, with an answer for another user between them (docs/spec/10,
 * section 6.2). A different second answer can hold something of the other user.
 */
final class OwnAnswers {

    private OwnAnswers() {}

    /**
     * What is wrong with the two answers.
     *
     * @param mayChange the fields that are new in each answer. Each of them must change, so the
     *     list has no name too many
     */
    static List<String> problems(
            Set<String> mayChange, HttpResponse<String> first, HttpResponse<String> second) {
        List<String> problems = new ArrayList<>();
        for (String name : mayChange) {
            if (Objects.equals(
                    new JsonObject(first.body()).getValue(name),
                    new JsonObject(second.body()).getValue(name))) {
                problems.add("the field " + name + " may change, but it stays the same");
            }
        }
        if (!without(mayChange, first).equals(without(mayChange, second))) {
            problems.add("the answer for B changes after a request of A");
        }
        return problems;
    }

    private static String without(Set<String> names, HttpResponse<String> answer) {
        if (names.isEmpty()) {
            return withoutRequestId(answer);
        }
        Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.putAll(answer.headers().map());
        headers.remove(ResponseHeaders.REQUEST_ID);
        // A time can have fewer digits, and then the body is shorter.
        headers.remove("Content-Length");
        JsonObject body = new JsonObject(answer.body());
        names.forEach(body::remove);
        return answer.statusCode() + " " + headers + " " + body.encode();
    }
}
