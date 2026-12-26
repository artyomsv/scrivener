package docvault.arch;

import docvault.arch.JavaFile.Part;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The REST methods of a Java file, read from their annotations.
 *
 * @param method for example GET, or empty when only a path is there
 * @param path the whole template, or empty when it is no plain text
 * @param state the state in the annotation Needs, or empty
 * @param hasFreshCheck it has the annotation FreshCheck
 * @param id the operation ID in the annotation Operation, or empty
 */
record RestMethods(
        String file,
        int line,
        String method,
        String path,
        String state,
        boolean hasFreshCheck,
        String id) {

    private static final Pattern METHOD =
            Pattern.compile("@(?:[\\w.]+\\.)?(GET|HEAD|POST|PUT|PATCH|DELETE|OPTIONS)\\b");

    private static final Pattern PATH = Pattern.compile("@(?:[\\w.]+\\.)?Path\\b");

    private static final Pattern PLAIN_PATH =
            Pattern.compile("@(?:[\\w.]+\\.)?Path\\s*\\(\\s*\"([^\"]*)\"\\s*\\)");

    private static final Pattern NEEDS =
            Pattern.compile("@(?:[\\w.]+\\.)?Needs\\s*\\(\\s*(?:[\\w.]+\\.)?(\\w+)\\s*\\)");

    private static final Pattern FRESH_CHECK = Pattern.compile("@(?:[\\w.]+\\.)?FreshCheck\\b");

    private static final Pattern OPERATION =
            Pattern.compile(
                    "@(?:[\\w.]+\\.)?Operation\\s*\\([^)]*?\\boperationId\\s*=\\s*\"([^\"]*)\"");

    /** All REST methods of the product. The tests have resources of their own. */
    static List<RestMethods> of(Repository repository) {
        List<RestMethods> found = new ArrayList<>();
        for (String path : repository.pathsEndingWith(".java")) {
            if (path.contains("/src/main/java/")) {
                found.addAll(ofFile(path, repository.text(path)));
            }
        }
        return found;
    }

    private static List<RestMethods> ofFile(String path, String text) {
        JavaFile file = JavaFile.read(text);
        List<RestMethods> found = new ArrayList<>();
        for (Part method : file.methods()) {
            // The parameters can have annotations too, for example PathParam.
            String head = annotations(file, method);
            String verb = first(METHOD, head);
            boolean hasPath = PATH.matcher(head).find();
            if (!verb.isEmpty() || hasPath) {
                found.add(
                        new RestMethods(
                                path,
                                file.firstLine(method),
                                verb,
                                template(file, method, hasPath),
                                first(NEEDS, head),
                                FRESH_CHECK.matcher(head).find(),
                                first(OPERATION, withTexts(file, method))));
            }
        }
        return found;
    }

    private static String annotations(JavaFile file, Part method) {
        String head = file.head(method);
        String parameters = file.parameters(method);
        int end = parameters.isEmpty() ? head.length() : head.lastIndexOf(parameters);
        return head.substring(0, end);
    }

    /** The head of the class counts too. A path that is no plain text gives an empty template. */
    private static String template(JavaFile file, Part method, boolean hasPath) {
        String start = "";
        for (Part type : file.types()) {
            if (type.head().equals(method.head().owner())) {
                start = first(PLAIN_PATH, withTexts(file, type));
            }
        }
        String end = first(PLAIN_PATH, withTexts(file, method));
        return start.isEmpty() || (hasPath && end.isEmpty()) ? "" : start + end;
    }

    /** The head without comments, but with its texts. */
    private static String withTexts(JavaFile file, Part part) {
        return Comments.remove(".java", file.headWithComments(part));
    }

    private static String first(Pattern pattern, String text) {
        Matcher found = pattern.matcher(text);
        return found.find() ? found.group(1) : "";
    }
}
