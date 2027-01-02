package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;

import docvault.stack.ExportText.Language;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/**
 * Reads an export as a person does who has only the ZIP files and README.txt in them. It unpacks
 * the parts with the ZIP library of Java and does each check that the text names. It knows nothing
 * of the app and nothing of the files that were uploaded: {@link ExportReaderTest} compares them.
 */
final class ExportReader {

    private static final String SUMS = "SHA256SUMS";

    private static final Pattern ORIGINAL = Pattern.compile("originals/(\\d{5,})_.+");

    /** An object without another one inside. */
    private static final Pattern OBJECT = Pattern.compile("\\{[^{}]*\\}");

    private static final Pattern NUMBER = Pattern.compile("\"number\"\\s*:\\s*(\\d+)");

    private static final Pattern REASON = Pattern.compile("\"reason\"\\s*:\\s*\"([^\"]+)\"");

    private final Path zips;

    private final Path folder;

    /** The folder of each part that opened. */
    private final Map<Integer, Path> parts = new TreeMap<>();

    /** The hash of each file, by the number of its part and its path. */
    private final Map<String, String> hashes = new TreeMap<>();

    /** The path of each original with the number of its part, by its own number. */
    private final Map<Integer, String> originals = new TreeMap<>();

    /** The numbers and reasons of all files missing.csv. */
    private final Map<Integer, String> missing = new TreeMap<>();

    private final List<String> problems = new ArrayList<>();

    private List<Map<String, String>> documents = List.of();

    private ExportText text;

    private ExportReader(Path zips, Path folder) {
        this.zips = zips;
        this.folder = folder;
    }

    /**
     * @param zips the folder with the ZIP files
     * @param folder an empty one for their content
     */
    static ExportReader read(Path zips, Path folder, Language language)
            throws IOException, InterruptedException, GeneralSecurityException {
        ExportReader reader = new ExportReader(zips, folder);
        reader.unpack(1);
        if (!reader.parts.isEmpty()) {
            reader.text = new ExportText(reader.content("README.txt"), language);
            reader.check();
        }
        return reader;
    }

    private void check() throws IOException, InterruptedException, GeneralSecurityException {
        text.silentAbout().forEach(words -> problems.add("README.txt does not say: " + words));
        for (int part = 2; part <= text.parts(); part++) {
            unpack(part);
        }
        for (Map.Entry<Integer, Path> part : parts.entrySet()) {
            checkTheSums(part.getKey(), part.getValue());
            runTheCommand(part.getKey(), part.getValue());
            readMissing(part.getValue());
        }
        checkTheNumbers();
        checkTheDocuments();
        checkTheLog();
    }

    private void unpack(int part) throws IOException, GeneralSecurityException {
        String name = "export-" + part + ".zip";
        if (!Files.exists(zips.resolve(name))) {
            problems.add(name + " is missing");
            return;
        }
        Path target = Files.createDirectories(folder.resolve("part-" + part));
        try (ZipFile zip = new ZipFile(zips.resolve(name).toFile())) {
            for (ZipEntry entry : Collections.list(zip.entries())) {
                unpack(part, zip, entry, target);
            }
            parts.put(part, target);
        } catch (ZipException e) {
            problems.add(name + " does not open");
        }
    }

    private void unpack(int part, ZipFile zip, ZipEntry entry, Path target)
            throws IOException, GeneralSecurityException {
        Path file = target.resolve(entry.getName()).normalize();
        if (!file.startsWith(target)) {
            throw new AssertionError("a name leaves its folder");
        }
        Files.createDirectories(file.getParent());
        try (InputStream content = zip.getInputStream(entry)) {
            Files.copy(content, file);
        }
        String place = part + "/" + entry.getName();
        hashes.put(place, ExportedFiles.hashOf(Files.newInputStream(file)));
        Matcher original = ORIGINAL.matcher(entry.getName());
        if (original.matches()) {
            originals.put(Integer.valueOf(original.group(1)), place);
        }
    }

    /** A file of part 1. */
    private String content(String name) throws IOException {
        return Files.readString(parts.get(1).resolve(name), UTF_8);
    }

    /**
     * Each other file of the part has its right hash in the list, and the list has no other one.
     */
    private void checkTheSums(int part, Path place) throws IOException {
        Set<String> without = new TreeSet<>();
        hashes.keySet().stream()
                .filter(file -> file.startsWith(part + "/") && !file.equals(part + "/" + SUMS))
                .forEach(without::add);
        for (String line : Files.readAllLines(place.resolve(SUMS), UTF_8)) {
            String[] sum = line.split(" {2}", 2);
            String file = part + "/" + sum[1];
            if (!sum[0].equals(hashes.get(file))) {
                problems.add(file + " is not as its checksum says");
            }
            without.remove(file);
        }
        without.forEach(file -> problems.add(file + " has no checksum"));
    }

    private void runTheCommand(int part, Path place) throws IOException, InterruptedException {
        List<String> command =
                text.language() == Language.GERMAN
                        ? List.of("pwsh", "-NoProfile", "-Command", text.command())
                        : List.of(text.command().split(" "));
        // nosemgrep: command-injection-process-builder the words come from our own README.txt
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(place.toFile()).redirectErrorStream(true);
        builder.environment().put("LC_ALL", "C.UTF-8");
        Process process = builder.start();
        process.getOutputStream().close();
        List<String> lines;
        try (InputStream output = process.getInputStream()) {
            lines = new String(output.readAllBytes(), UTF_8).lines().toList();
        }
        process.waitFor();
        lines.stream()
                .filter(line -> !text.isGood(line))
                .forEach(line -> problems.add("the command says for part " + part + ": " + line));
        int files = Files.readAllLines(place.resolve(SUMS), UTF_8).size();
        if (lines.size() < files) {
            problems.add("the command has only " + lines.size() + " lines for part " + part);
        }
    }

    private void readMissing(Path place) throws IOException {
        Path file = place.resolve("missing.csv");
        if (Files.exists(file)) {
            for (Map<String, String> row : ExportTable.rows(Files.readString(file, UTF_8))) {
                missing.put(Integer.valueOf(row.get("number")), row.get("reason"));
                explain(row.get("reason"));
            }
        }
    }

    private void explain(String reason) {
        if (!text.reasons().contains(reason)) {
            problems.add("README.txt does not explain " + reason);
        }
    }

    /** Sections 2 and 3: no number is missing in silence, and the sums of the text are right. */
    private void checkTheNumbers() throws IOException {
        Set<Integer> known = new TreeSet<>(originals.keySet());
        known.addAll(missing.keySet());
        int last = known.stream().mapToInt(Integer::intValue).max().orElse(0);
        for (int number = 1; number <= last; number++) {
            if (!known.contains(number)) {
                problems.add("original " + number + " is in no part and in no missing.csv");
            }
        }
        String export = content("export.json");
        List<String> skipped =
                OBJECT.matcher(export.substring(export.indexOf("\"skipped\"")))
                        .results()
                        .map(one -> one.group())
                        .toList();
        // Of these, part 1 knew already that there is no original.
        for (String one : skipped) {
            Matcher number = NUMBER.matcher(one);
            if (number.find()) {
                known.remove(Integer.valueOf(number.group(1)));
            }
            Matcher reason = REASON.matcher(one);
            explain(reason.find() ? reason.group(1) : "an upload without a reason");
        }
        compare("originals", text.originals(), known.size());
        compare("uploads without an original", text.missing(), skipped.size());
    }

    private void compare(String what, int said, int found) {
        if (said != found) {
            problems.add("README.txt says " + said + " " + what + ", and there are " + found);
        }
    }

    /** Section 4: each row names a file of its part or says why there is none. */
    private void checkTheDocuments() throws IOException {
        documents = ExportTable.rows(content("data/documents.csv"));
        compare("documents", text.documents(), documents.size());
        Set<String> without = new TreeSet<>(originals.values());
        for (Map<String, String> row : documents) {
            String file = row.get("part") + "/" + row.get("original");
            if (row.get("original").isEmpty()) {
                explain(row.get("original_missing"));
            } else if (!without.remove(file) && !isMissing(row.get("original"))) {
                problems.add("documents.csv names " + file + ", and it is not there");
            }
        }
        without.forEach(file -> problems.add(file + " is not in documents.csv"));
    }

    private boolean isMissing(String path) {
        Matcher original = ORIGINAL.matcher(path);
        return original.matches() && missing.containsKey(Integer.valueOf(original.group(1)));
    }

    private void checkTheLog() throws IOException {
        int files = stored().size();
        if (files < originals.size()) {
            problems.add("the access log has only " + files + " stored files");
        }
    }

    /** The IDs of the uploads in the access log. */
    List<String> stored() throws IOException {
        Language language = text.language();
        return ExportTable.rows(content("data/access-log.csv")).stream()
                .filter(row -> row.get(language.column()).equals(language.stored()))
                .map(row -> row.get("record"))
                .toList();
    }

    /** All that a person would notice. Empty for an export that is whole. */
    List<String> problems() {
        return problems;
    }

    /** The files below "originals", by their numbers. */
    Map<Integer, String> originals() {
        return originals;
    }

    String hashOf(String file) {
        return hashes.get(file);
    }

    Map<Integer, String> missing() {
        return missing;
    }

    List<Map<String, String>> documents() {
        return documents;
    }

    ExportText text() {
        return text;
    }
}
