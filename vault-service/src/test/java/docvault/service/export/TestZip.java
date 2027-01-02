package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Opens a ZIP as a program of the person does: by the list at its end. */
public final class TestZip {

    /** Of part 1, in their order. */
    public static final List<String> FIRST_FILES =
            List.of(
                    "README.txt",
                    "export.json",
                    "data/documents.csv",
                    "data/vault.csv",
                    "data/vault.json",
                    "data/access-log.csv");

    private final Map<String, byte[]> files;

    private TestZip(Map<String, byte[]> files) {
        this.files = files;
    }

    /** A file without its end is an IOException. */
    public static TestZip of(byte[] zip) throws IOException {
        Path file = Files.createTempFile("TEST-part", ".zip");
        try {
            Files.write(file, zip);
            try (ZipFile opened = new ZipFile(file.toFile())) {
                Map<String, byte[]> files = new LinkedHashMap<>();
                for (ZipEntry entry : Collections.list(opened.entries())) {
                    try (InputStream content = opened.getInputStream(entry)) {
                        files.put(entry.getName(), content.readAllBytes());
                    }
                }
                return new TestZip(files);
            }
        } finally {
            Files.delete(file);
        }
    }

    /** In the order of the ZIP. */
    public List<String> names() {
        return List.copyOf(files.keySet());
    }

    /** Without the files that only part 1 has. They are all there, before each other file. */
    public List<String> namesAfterTheTables() {
        assertEquals(FIRST_FILES, names().subList(0, FIRST_FILES.size()));
        return names().subList(FIRST_FILES.size(), names().size());
    }

    public byte[] bytes(String name) {
        return files.get(name);
    }

    /** Without the mark at the start of a table. */
    public String text(String name) {
        return new String(bytes(name), StandardCharsets.UTF_8).replace("\uFEFF", "");
    }

    /** SHA256SUMS is the last file, and it is right for each other one. */
    public void assertSums() throws NoSuchAlgorithmException {
        assertEquals(PartZip.SUMS, names().getLast());
        StringBuilder expected = new StringBuilder();
        for (String name : names().subList(0, names().size() - 1)) {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(bytes(name));
            String line = HexFormat.of().formatHex(hash) + "  " + name + "\n";
            expected.append(line);
        }
        // With each line end, because sha256sum itself also takes CR LF.
        assertEquals(expected.toString(), text(PartZip.SUMS));
    }
}
