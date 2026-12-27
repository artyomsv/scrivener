package docvault.service.web;

import io.vertx.core.json.JsonObject;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Two answers for the same user, with an answer for another user between them (docs/spec/10,
 * section 6.2). A different second answer can hold something of the other user.
 */
final class OwnAnswers {

    /**
     * The server writes Max-Age and then the same end once more as a time: now plus Max-Age. So a
     * cookie that is deleted has another Expires in each second. Group 1 stays.
     */
    private static final Pattern TIME_OF_MAX_AGE =
            Pattern.compile(
                    "(; Max-Age=\\d+; Expires=)[A-Z][a-z]{2}, \\d{2} [A-Z][a-z]{2} \\d{4}"
                        + " \\d{2}:\\d{2}:\\d{2} GMT(?=;|$)");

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
        List<String> different = differences(mayChange, first, second);
        if (!different.isEmpty()) {
            problems.add(
                    "the answer for B changes after a request of A: "
                            + String.join(", ", different));
        }
        return problems;
    }

    /** Only the names, because a value can be a secret or a text of the other user. */
    private static List<String> differences(
            Set<String> mayChange, HttpResponse<String> first, HttpResponse<String> second) {
        List<String> different = new ArrayList<>();
        if (first.statusCode() != second.statusCode()) {
            different.add("status");
        }
        Map<String, List<String>> before = headers(first);
        Map<String, List<String>> after = headers(second);
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        names.addAll(before.keySet());
        names.addAll(after.keySet());
        for (String name : names) {
            if (!Objects.equals(before.get(name), after.get(name))) {
                different.add("header " + name.toLowerCase(Locale.ROOT) + after.get(name));
            }
        }
        if (!body(mayChange, first).equals(body(mayChange, second))) {
            different.add("body");
        }
        return different;
    }

    private static Map<String, List<String>> headers(HttpResponse<String> answer) {
        Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.putAll(answer.headers().map());
        headers.remove(ResponseHeaders.REQUEST_ID);
        // The whole body is compared, and a time in it can have fewer digits.
        headers.remove("Content-Length");
        headers.computeIfPresent(
                "Set-Cookie",
                (name, cookies) -> cookies.isEmpty() ? List.of(withoutTheTime("")) : null);
        return headers;
    }

    private static String withoutTheTime(String cookie) {
        return TIME_OF_MAX_AGE.matcher(cookie).replaceFirst("$1");
    }

    private static String body(Set<String> mayChange, HttpResponse<String> answer) {
        String body =
                answer.headers()
                        .firstValue(ResponseHeaders.REQUEST_ID)
                        .map(id -> answer.body().replace(id, ""))
                        .orElse(answer.body());
        if (mayChange.isEmpty()) {
            return body;
        }
        JsonObject fields = new JsonObject(body);
        mayChange.forEach(fields::remove);
        return fields.encode();
    }
}
