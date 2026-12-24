package docvault.arch;

import java.util.Arrays;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Puts spaces in the place of comments. In doubt a comment stays, because a rule that reports too
 * much is seen, and a rule that misses code is not.
 */
final class Comments {

    /** A part of a text from one mark to the next. Marks inside of it have no meaning. */
    private record Span(String open, String close, boolean escapes, boolean comment) {

        Span asComment() {
            return new Span(open, close, escapes, true);
        }
    }

    private static final List<Span> JAVA =
            List.of(
                    new Span("\"\"\"", "\"\"\"", true, false),
                    new Span("\"", "\"", true, false),
                    new Span("'", "'", true, false),
                    new Span("//", "\n", false, true),
                    new Span("/*", "*/", false, true));

    private static final List<Span> SQL =
            List.of(
                    new Span("'", "'", false, false),
                    new Span("\"", "\"", false, false),
                    new Span("--", "\n", false, true),
                    new Span("/*", "*/", false, true));

    private static final List<Span> MARKDOWN = List.of(new Span("<!--", "-->", false, true));

    private Comments() {}

    static String remove(String path, String text) {
        if (hasEnd(path, ".java", ".kt", ".kts")) {
            return removeSpans(text, JAVA);
        }
        if (hasEnd(path, ".sql")) {
            return removeSpans(text, SQL);
        }
        if (hasEnd(path, ".md")) {
            return removeSpans(text, MARKDOWN);
        }
        if (hasEnd(path, ".yml", ".yaml", ".toml", ".sh")) {
            return eachLine(text, Comments::removeEndOfLine);
        }
        if (hasEnd(path, "Dockerfile", ".properties", ".lock", "requirements.txt")) {
            return eachLine(text, line -> line.stripLeading().startsWith("#") ? blank(line) : line);
        }
        return text;
    }

    /** Java code without comments and texts in quotes. Each character keeps its place. */
    static String removeWithTexts(String java) {
        return removeSpans(java, JAVA.stream().map(Span::asComment).toList());
    }

    private static boolean hasEnd(String path, String... ends) {
        return Stream.of(ends).anyMatch(path::endsWith);
    }

    private static String removeSpans(String text, List<Span> spans) {
        StringBuilder result = new StringBuilder(text.length());
        int at = 0;
        while (at < text.length()) {
            Span span = spanAt(text, at, spans);
            int end = span == null ? at + 1 : endOf(span, text, at);
            String part = text.substring(at, end);
            result.append(span != null && span.comment() ? blank(part) : part);
            at = end;
        }
        return result.toString();
    }

    private static Span spanAt(String text, int at, List<Span> spans) {
        for (Span span : spans) {
            if (text.startsWith(span.open(), at)) {
                return span;
            }
        }
        return null;
    }

    private static int endOf(Span span, String text, int start) {
        int at = start + span.open().length();
        while (at < text.length()) {
            if (text.startsWith(span.close(), at)) {
                return at + span.close().length();
            }
            at += span.escapes() && text.charAt(at) == '\\' ? 2 : 1;
        }
        return text.length();
    }

    private static String eachLine(String text, UnaryOperator<String> change) {
        return Arrays.stream(text.split("\n", -1)).map(change).collect(Collectors.joining("\n"));
    }

    /** A "#" starts a comment only after a space, and not inside of quotes. */
    private static String removeEndOfLine(String line) {
        for (int at = line.indexOf('#'); at >= 0; at = line.indexOf('#', at + 1)) {
            String before = line.substring(0, at);
            boolean alone = at == 0 || Character.isWhitespace(line.charAt(at - 1));
            if (alone && isClosed(before, '\'') && isClosed(before, '"')) {
                return before + blank(line.substring(at));
            }
        }
        return line;
    }

    private static boolean isClosed(String text, char quote) {
        return text.chars().filter(character -> character == quote).count() % 2 == 0;
    }

    private static String blank(String part) {
        char[] blank = part.toCharArray();
        for (int index = 0; index < blank.length; index++) {
            blank[index] = blank[index] == '\n' ? '\n' : ' ';
        }
        return String.valueOf(blank);
    }
}
