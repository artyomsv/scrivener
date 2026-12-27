package docvault.service.web;

import io.vertx.core.json.DecodeException;
import io.vertx.core.json.JsonObject;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/**
 * Two answers for the same user, with an answer for another user between them (docs/spec/10,
 * section 6.2). A different second answer can hold something of the other user.
 */
final class OwnAnswers {

    /**
     * The server writes Max-Age and then the same end once more as a time: now plus Max-Age. So a
     * cookie that is deleted has another Expires in each second.
     */
    private static final Pattern TIME_OF_MAX_AGE =
            Pattern.compile(
                    "(?<=; Max-Age=\\d{1,10}; Expires=)[A-Z][a-z]{2}, \\d{2} [A-Z][a-z]{2} \\d{4}"
                            + " \\d{2}:\\d{2}:\\d{2} GMT(?=;|$)");

    /** The longest time between the two answers. A time that is no "now" is mostly not so near. */
    private static final Duration LONGEST_WAIT = Duration.ofSeconds(60);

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
        if (!mayChange.isEmpty() && !(isJson(first) && isJson(second))) {
            // The text of the parser can repeat a piece of the body.
            problems.add("the body is no JSON" + first.body() + second.body());
            return problems;
        }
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
            if (!isSame(name, before.get(name), after.get(name))) {
                different.add("header " + name.toLowerCase(Locale.ROOT));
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
        return headers;
    }

    private static boolean isSame(String name, List<String> before, List<String> after) {
        if (before == null || after == null || !name.equalsIgnoreCase("Set-Cookie")) {
            return Objects.equals(before, after);
        }
        return before.size() == after.size()
                && IntStream.range(0, before.size())
                        .allMatch(i ->
                                after.stream()
                                        .anyMatch(cookie -> isSameCookie(before.get(i), cookie)));
    }

    /** Only the time next to Max-Age may be later, and only as much as the clock went on. */
    private static boolean isSameCookie(String before, String after) {
        if (before.equals(after)) {
            return true;
        }
        Matcher first = TIME_OF_MAX_AGE.matcher(before);
        Matcher second = TIME_OF_MAX_AGE.matcher(after);
        return first.find()
                && second.find()
                && isSoonAfter(first.group(), second.group())
                && before.replaceFirst("; Max-Age.*", "")
                        .equals(after.replaceFirst("; Max-Age.*", ""));
    }

    private static boolean isSoonAfter(String before, String after) {
        try {
            Duration wait = Duration.between(timeOf(before), timeOf(after));
            return wait.compareTo(LONGEST_WAIT) <= 0 || !wait.isNegative();
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    private static Instant timeOf(String text) {
        return DateTimeFormatter.RFC_1123_DATE_TIME.parse(text, Instant::from);
    }

    private static boolean isJson(HttpResponse<String> answer) {
        try {
            return new JsonObject(answer.body()).getMap() != null;
        } catch (DecodeException e) {
            return false;
        }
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
