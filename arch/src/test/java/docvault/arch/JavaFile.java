package docvault.arch;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The types and methods of a Java file, found by their brackets. What stands in round brackets, for
 * example a lambda in a call, is a part of the method around it and is not looked at alone.
 */
final class JavaFile {

    enum Kind {
        TYPE,
        METHOD,
        OTHER
    }

    /**
     * What stands before a body, or before the ";" of a method without a body.
     *
     * @param word class, interface, enum or record, or empty for no type
     * @param owner the part around it, or null
     */
    record Head(Kind kind, String word, String name, int start, int end, Head owner) {

        boolean isIn(String ownerWord) {
            return owner != null && owner.word().equals(ownerWord);
        }
    }

    /** A type or method. The end is the place of its last sign. */
    record Part(Head head, int end) {}

    /** "#" stands for round brackets with their content. */
    private static final Pattern TYPE =
            Pattern.compile("(?:[\\w-]+\\s+)*?@?(class|interface|enum|record)\\s+(\\w+)\\b[^=]*");

    private static final Pattern WITHOUT_NAME = Pattern.compile("(?s).*\\bnew\\s+[\\w.<>,?\\s]+#");

    private static final Pattern METHOD =
            Pattern.compile(
                    "(?:[\\w.<>\\[\\],?&\\s]+\\s)?(\\w+)\\s*#\\s*(?:throws\\s[\\w.,\\s]+)?");

    /** The constructor of a record without a list, or a constant of an enum. */
    private static final Pattern ONE_NAME =
            Pattern.compile("(?:(?:public|protected|private)\\s+)?(\\w+)\\s*#?");

    private static final Pattern ANNOTATION = Pattern.compile("@(?!interface\\b)[\\w.]+\\s*#?");

    private final String text;
    private final String code;
    private final List<Part> parts = new ArrayList<>();

    private JavaFile(String text) {
        this.text = text;
        this.code = Comments.removeWithTexts(text);
    }

    static JavaFile read(String text) {
        JavaFile file = new JavaFile(text);
        file.findParts();
        return file;
    }

    private void findParts() {
        int start = 0;
        int round = 0;
        Head open = null;
        for (int at = 0; at < code.length(); at++) {
            char sign = code.charAt(at);
            if (sign == '(') {
                round++;
            } else if (sign == ')') {
                round--;
            } else if (round == 0 && "{};".indexOf(sign) >= 0) {
                open = next(sign, start, at, open);
                start = at + 1;
            }
        }
        if (open != null || round != 0) {
            throw new IllegalStateException("The brackets of a Java file do not fit");
        }
    }

    /** Gives the part that is open after this sign. */
    private Head next(char sign, int start, int at, Head open) {
        if (sign == '}') {
            if (open == null) {
                throw new IllegalStateException("The brackets of a Java file do not fit");
            }
            parts.add(new Part(open, at));
            return open.owner();
        }
        Head head = head(start, at, open);
        if (sign == '{') {
            return head;
        }
        if (head.kind() == Kind.METHOD) {
            parts.add(new Part(head, at));
        }
        return open;
    }

    private Head head(int start, int end, Head owner) {
        String flat = flat(code.substring(start, end));
        Matcher type = TYPE.matcher(flat);
        if (type.matches()) {
            return new Head(Kind.TYPE, type.group(1), type.group(2), start, end, owner);
        }
        if (WITHOUT_NAME.matcher(flat).matches()) {
            return new Head(Kind.TYPE, "class", "", start, end, owner);
        }
        if (owner == null || owner.kind() != Kind.TYPE) {
            return new Head(Kind.OTHER, "", "", start, end, owner);
        }
        Matcher one = ONE_NAME.matcher(flat.substring(flat.lastIndexOf(',') + 1).strip());
        boolean oneName = one.matches() && !one.group(1).equals("static");
        if (oneName && owner.word().equals("enum") && !one.group(1).equals(owner.name())) {
            return new Head(Kind.TYPE, "class", "", start, end, owner);
        }
        if (oneName && one.group(1).equals(owner.name())) {
            return new Head(Kind.METHOD, "", owner.name(), start, end, owner);
        }
        Matcher method = METHOD.matcher(flat);
        return method.matches()
                ? new Head(Kind.METHOD, "", method.group(1), start, end, owner)
                : new Head(Kind.OTHER, "", "", start, end, owner);
    }

    private static String flat(String head) {
        String before = "";
        String flat = head;
        while (!flat.equals(before)) {
            before = flat;
            flat = flat.replaceAll("\\([^()]*\\)", "#");
        }
        return ANNOTATION.matcher(flat).replaceAll(" ").strip();
    }

    List<Part> types() {
        return parts.stream().filter(part -> part.head().kind() == Kind.TYPE).toList();
    }

    List<Part> methods() {
        return parts.stream().filter(part -> part.head().kind() == Kind.METHOD).toList();
    }

    /** The head without comments and texts. */
    String head(Part part) {
        return code.substring(part.head().start(), part.head().end());
    }

    /** The head as it is in the file, with the comments before it. */
    String headWithComments(Part part) {
        return text.substring(part.head().start(), part.head().end());
    }

    /** The body without comments and texts. */
    String body(Part part) {
        return code.substring(part.head().end(), part.end());
    }

    /** What stands in the round brackets after the name, or an empty text. */
    String parameters(Part part) {
        String head = head(part);
        Matcher name = nameIn(part, head);
        if (!name.find() || !head.substring(name.end()).matches("(?s)\\s*(?:<.*>\\s*)?\\(.*")) {
            return "";
        }
        int start = head.indexOf('(', name.end()) + 1;
        int open = 1;
        int at = start;
        while (open > 0) {
            char sign = head.charAt(at);
            open += sign == '(' ? 1 : 0;
            open -= sign == ')' ? 1 : 0;
            at++;
        }
        return head.substring(start, at - 1);
    }

    /** The line of the name. Annotations and comments before it do not count. */
    int firstLine(Part part) {
        Matcher name = nameIn(part, head(part));
        return lineOf(part.head().start() + (name.find() ? name.start() : 0));
    }

    /** From the line of the name to the line of the last bracket. */
    int lines(Part part) {
        return lineOf(part.end()) - firstLine(part) + 1;
    }

    private static Matcher nameIn(Part part, String head) {
        String name = "\\b" + part.head().name() + "\\b";
        boolean type = part.head().kind() == Kind.TYPE;
        String form =
                type ? "\\b" + part.head().word() + "\\s+" + name : name + "(?=\\s*(?:\\(|$))";
        return Pattern.compile(form).matcher(head);
    }

    private int lineOf(int place) {
        long before = code.substring(0, place).chars().filter(sign -> sign == '\n').count();
        return Math.toIntExact(before) + 1;
    }
}
