import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Makes TEST pages of about 2,000 characters. The words are real German words, the text has no meaning.
 *
 * <p>Rank 1 to about 12,500: the words of the German Debian handbook, most used first. After them: the other
 * words of the Ubuntu word list, short words roughly first. A word at rank r is drawn with the
 * weight 1 / (r + 2.7)^s.
 */
final class Pages {
    static final int PAGE_LENGTH = 2_000;
    private static final int LINE_LENGTH = 85;
    private static final Pattern PARAGRAPH = Pattern.compile("<div class=\"para\">(.*?)</div>", Pattern.DOTALL);
    private static final Pattern WORD = Pattern.compile("\\p{L}+");
    private static final Pattern ENGLISH = Pattern.compile("\\b(the|of|to|is|with|this)\\b");

    /** The words of the handbook in their true order. Only used to compare the made text with real text. */
    final List<String> realText;

    private final String[] words;
    private final double[] sums;
    private final SplittableRandom random;

    Pages(Path root, double exponent, long seed) throws IOException {
        random = new SplittableRandom(seed);
        realText = readHandbook(root.resolve("usr/share/doc/debian-handbook/html/de-DE"));
        words = rank(realText, root.resolve("usr/share/dict/ngerman"));
        sums = new double[words.length];
        double sum = 0;
        for (int i = 0; i < words.length; i++) {
            sum += 1 / Math.pow(i + 1 + 2.7, exponent);
            sums[i] = sum;
        }
    }

    int rankedWords() {
        return words.length;
    }

    private static List<String> readHandbook(Path folder) throws IOException {
        List<Path> files;
        try (Stream<Path> all = Files.list(folder)) {
            files = all.filter(file -> file.toString().endsWith(".html")).sorted().toList();
        }
        List<String> result = new ArrayList<>();
        for (Path file : files) {
            Matcher paragraphs = PARAGRAPH.matcher(Files.readString(file));
            while (paragraphs.find()) {
                String text = paragraphs.group(1).replaceAll("<[^>]+>", " ").replaceAll("&[^;]+;", " ");
                if (ENGLISH.matcher(text).find()) {
                    continue; // not translated
                }
                Matcher found = WORD.matcher(text);
                while (found.find()) {
                    result.add(found.group());
                }
            }
        }
        return result;
    }

    private String[] rank(List<String> text, Path list) throws IOException {
        Map<String, Integer> counts = new HashMap<>();
        text.forEach(word -> counts.merge(word, 1, Integer::sum));
        List<String> result = new ArrayList<>(counts.keySet());
        result.sort(Comparator.comparing((String word) -> -counts.get(word)).thenComparing(word -> word));
        Map<String, Double> places = new HashMap<>();
        for (String word : Files.readAllLines(list)) {
            if (WORD.matcher(word).matches() && !counts.containsKey(word)) {
                places.put(word, word.length() + random.nextDouble() * 12);
            }
        }
        List<String> rest = new ArrayList<>(places.keySet());
        rest.sort(Comparator.comparing((String word) -> places.get(word)).thenComparing(word -> word));
        result.addAll(rest);
        return result.toArray(String[]::new);
    }

    String word() {
        int place = Arrays.binarySearch(sums, random.nextDouble() * sums[sums.length - 1]);
        return words[Math.min(place < 0 ? -place - 1 : place, words.length - 1)];
    }

    /** One word of the page: 4 of 100 are numbers, 1 of 100 has one wrong letter like after OCR. */
    private String token() {
        int dice = random.nextInt(100);
        if (dice < 2) {
            return "TEST-" + random.nextInt(100_000, 1_000_000);
        }
        if (dice < 4) {
            return random.nextBoolean() ? "CHF 0.01" : "01.01.1970";
        }
        String word = word();
        if (dice == 4) {
            int place = random.nextInt(word.length());
            char wrong = (char) ('a' + random.nextInt(26));
            return word.substring(0, place) + wrong + word.substring(place + 1);
        }
        return word;
    }

    String page(int document, int page) {
        StringBuilder text = new StringBuilder("TEST-document " + document + " page " + page + "\n");
        int lineStart = text.length();
        while (text.length() < PAGE_LENGTH) {
            String token = token();
            boolean lineFull = text.length() - lineStart + token.length() > LINE_LENGTH;
            if (lineFull && token.length() > 10 && WORD.matcher(token).matches() && random.nextBoolean()) {
                int cut = token.length() / 2;
                text.append(token, 0, cut).append("-\n");
                lineStart = text.length();
                text.append(token.substring(cut));
            } else {
                if (lineFull) {
                    text.setCharAt(text.length() - 1, '\n');
                    lineStart = text.length();
                }
                text.append(token);
            }
            text.append(random.nextInt(12) == 0 ? ". " : " ");
        }
        return text.toString();
    }

    /** Different words after n words, in the real text and in a made text, to compare both curves. */
    static String curve(Path root, double exponent) throws IOException {
        Pages pages = new Pages(root, exponent, 1970);
        StringBuilder line = new StringBuilder();
        Set<String> real = new HashSet<>();
        Set<String> made = new HashSet<>();
        int size = pages.realText.size();
        for (int i = 1; i <= size; i++) {
            real.add(pages.realText.get(i - 1));
            made.add(pages.word());
            if (i == size || i % 50_000 == 0) {
                line.append(" after_").append(i).append("_real=").append(real.size()).append("_made=").append(made.size());
            }
        }
        return line.toString();
    }
}
