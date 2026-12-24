package docvault.arch;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The numbers behind the constants of one Java file. A time is a number of seconds. */
final class JavaConstants {

    static final String DECLARATION =
            "(?:(?:public|protected|private)\\s+)?static\\s+final\\s+[\\w.]+\\s+(\\w+)"
                    + "\\s*=\\s*([^;]+);";

    private static final Pattern CONSTANT = Pattern.compile(DECLARATION);

    /** A number, another constant or a Duration, and the sign after it. */
    private static final Pattern FACTOR =
            Pattern.compile(
                    "\\s*(?:Duration\\.of(Millis|Seconds|Minutes|Hours|Days)\\(([^()]*)\\)"
                            + "|(\\w+(?:\\.\\d+)?))\\s*([*/]|$)");

    private static final Map<String, String> SECONDS =
            Map.of(
                    "Millis", "0.001", "Seconds", "1", "Minutes", "60", "Hours", "3600", "Days",
                    "86400");

    private final Map<String, String> expressions = new HashMap<>();

    /** The code has no comments. */
    JavaConstants(String code) {
        Matcher constant = CONSTANT.matcher(code);
        while (constant.find()) {
            expressions.put(constant.group(1), constant.group(2));
        }
    }

    /** Empty when the expression is more than a product of such factors. */
    Optional<BigDecimal> valueOf(String expression) {
        try {
            return Optional.of(product(expression.strip()));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private BigDecimal product(String expression) {
        BigDecimal result = BigDecimal.ONE;
        String sign = "*";
        Matcher factor = FACTOR.matcher(expression);
        int at = 0;
        while (!sign.isEmpty()) {
            if (!factor.region(at, expression.length()).lookingAt()) {
                throw new NumberFormatException();
            }
            BigDecimal value = factorOf(factor.group(1), factor.group(2), factor.group(3));
            result =
                    sign.equals("*")
                            ? result.multiply(value)
                            : result.divide(value, MathContext.DECIMAL64);
            sign = factor.group(4);
            at = factor.end();
        }
        return result;
    }

    private BigDecimal factorOf(String unit, String amount, String word) {
        if (unit != null) {
            return product(amount).multiply(new BigDecimal(SECONDS.get(unit)));
        }
        if (Character.isDigit(word.charAt(0))) {
            return new BigDecimal(word.replaceAll("[_LlDdFf]", ""));
        }
        String expression = expressions.get(word);
        if (expression == null) {
            throw new NumberFormatException();
        }
        return product(expression);
    }
}
