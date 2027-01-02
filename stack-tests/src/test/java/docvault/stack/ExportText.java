package docvault.stack;

import java.util.List;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * README.txt of an export, read in one language. It knows the sentences that tell a person how to
 * read the export, and nothing of the app. {@link #silentAbout} names the ones that are not there,
 * so nobody can change the text and leave the reader without a source.
 */
final class ExportText {

    /** The words of one language. */
    enum Language {
        GERMAN(
                "Teile (ZIP-Dateien) dieses Exports",
                "Originale in allen Teilen",
                "Uploads ohne Original",
                "Dokumente in der Tabelle",
                "Get-Content ",
                "Datei gespeichert",
                List.of(
                        "Die ZIP-Dateien heissen export-1.zip, export-2.zip und so weiter.",
                        "Entpacken Sie jeden Teil in einen eigenen Ordner.",
                        "Die Nummern gehen über alle Teile, von 00001 an und ohne Lücke.",
                        "Eine Nummer, die es in keinem Ordner gibt, steht in missing.csv des"
                                + " Teils.",
                        "originals/ Ihre Dateien, genau so, wie Sie sie hochgeladen haben",
                        "data/documents.csv eine Zeile für jedes Dokument (nur in Teil 1)",
                        "data/access-log.csv Ihr Zugriffsprotokoll",
                        "und jeder Upload ohne Original (nur in Teil 1)",
                        "SHA256SUMS die Prüfsumme jeder anderen Datei dieses Teils",
                        "in export.json unter \"skipped\", mit einem dieser Gründe:",
                        "als Trenner nur das Semikolon",
                        "Ein ' am Anfang eines Textes ist von der App.",
                        "\"part\" und \"original\" nennen den Teil und die Datei.",
                        "dann steht der Grund in \"original_missing\".",
                        "Jede Datei, die Sie in den letzten 12 Monaten hochgeladen haben, hat eine"
                                + " Zeile \"Datei gespeichert\" in \"text_de\".",
                        "Jede Zeile soll mit OK beginnen.")),
        ENGLISH(
                "Parts (ZIP files) of this export",
                "Originals in all parts",
                "Uploads without an original",
                "Documents in the table",
                "shasum ",
                "File stored",
                List.of(
                        "The ZIP files are called export-1.zip, export-2.zip and so on.",
                        "Unpack each part into its own folder.",
                        "The numbers go on over all parts, from 00001 and without a gap.",
                        "A number that is in no folder is in missing.csv of its part.",
                        "originals/ your files, exactly as you uploaded them",
                        "data/documents.csv one row for each document (only in part 1)",
                        "data/access-log.csv your access log",
                        "and each upload without an original (only in part 1)",
                        "SHA256SUMS the checksum of each other file of this part",
                        "in export.json under \"skipped\", with one of these reasons:",
                        "only the semicolon as the separator",
                        "A ' at the start of a text comes from the app.",
                        "\"part\" and \"original\" name the part and the file.",
                        "the reason is in \"original_missing\".",
                        "Each file that you uploaded in the last 12 months has a line \"File"
                                + " stored\" in \"text_en\".",
                        "Each line should end with OK."));

        private final String parts;
        private final String originals;
        private final String missing;
        private final String documents;
        private final String command;
        private final String stored;
        private final List<String> sentences;

        Language(
                String parts,
                String originals,
                String missing,
                String documents,
                String command,
                String stored,
                List<String> sentences) {
            this.parts = parts;
            this.originals = originals;
            this.missing = missing;
            this.documents = documents;
            this.command = command;
            this.stored = stored;
            this.sentences = sentences;
        }

        /** The words of a stored file in the access log. */
        String stored() {
            return stored;
        }

        /** Of the access log, with the words in this language. */
        String column() {
            return this == GERMAN ? "text_de" : "text_en";
        }

        private boolean isGood(String line) {
            return this == GERMAN ? line.startsWith("OK ") : line.endsWith(": OK");
        }
    }

    private static final String SECOND_LANGUAGE = "\nENGLISH\n";

    /** A word of the app in front of its meaning. */
    private static final Pattern EXPLAINED = Pattern.compile("(?m)^([a-z_]+) {2,}\\S");

    private final Language language;

    private final String text;

    /**
     * @param whole README.txt, as the file has it
     */
    ExportText(String whole, Language language) {
        this.language = language;
        String lines = whole.replace("\r\n", "\n");
        int second = lines.indexOf(SECOND_LANGUAGE);
        text = language == Language.GERMAN ? lines.substring(0, second) : lines.substring(second);
    }

    /** What the reader has to know and the text does not say. */
    List<String> silentAbout() {
        String words = text.replaceAll("\\s+", " ");
        return language.sentences.stream().filter(one -> !words.contains(one)).toList();
    }

    int parts() {
        return number(language.parts);
    }

    int originals() {
        return number(language.originals);
    }

    int missing() {
        return number(language.missing);
    }

    int documents() {
        return number(language.documents);
    }

    private int number(String name) {
        return text.lines()
                .filter(line -> line.startsWith(name + ":"))
                .map(line -> Integer.parseInt(line.substring(name.length() + 1).strip()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("README.txt has no number: " + name));
    }

    /** The words for an original that is not there, from section 3. */
    Set<String> reasons() {
        String section = text.substring(text.indexOf("\n3. "), text.indexOf("\n4. "));
        return EXPLAINED
                .matcher(section)
                .results()
                .map((MatchResult found) -> found.group(1))
                .collect(Collectors.toSet());
    }

    /**
     * What the person copies into the window of a terminal: German for Windows, English for Mac.
     */
    String command() {
        return text.lines()
                .filter(line -> line.startsWith(language.command))
                .findFirst()
                .orElseThrow(() -> new AssertionError("README.txt has no command"));
    }

    boolean isGood(String line) {
        return language.isGood(line);
    }

    Language language() {
        return language;
    }
}
