import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Java side of the cross test, E02-10. The Python side is python/cross.py; both have the same steps
 * and the same commands: keys, make, check, vectors.
 */
final class Cross {
    private static final Map<String, Integer> SIZES = new LinkedHashMap<>();

    static {
        SIZES.put("0-bytes", 0);
        SIZES.put("1-byte", 1);
        SIZES.put("1-part", Suite1.FIRST_PART);
        SIZES.put("1-part-and-1-byte", Suite1.FIRST_PART + 1);
        SIZES.put("3-parts", Suite1.FIRST_PART + 2 * Suite1.NEXT_PART);
        SIZES.put("1-MiB", 1 << 20);
        SIZES.put("1-MiB-and-1-byte", (1 << 20) + 1);
        SIZES.put("3-MiB", 3 << 20);
    }

    private static final byte[] ONE = {1};
    private static final byte[] INT_ONE = {0, 0, 0, 1};
    private static final byte[] VAULT = id(1);
    private static final byte[] METHOD = id(2);
    private static final byte[] RECORD = id(3);
    private static final byte[] JOB = id(4);
    private static final byte[] VAULT_BYTES = counting(0x40);
    private static final byte[] DATA_BYTES = counting(0x60);
    private static final byte[] RESULT_SECRET = counting(0xc0);

    private static final byte[][] PACKET = {
        ascii("docvault/v1/seal/job-packet"), ONE, ONE, VAULT, JOB, INT_ONE, ascii("TEST-pod")
    };
    private static final byte[][] INPUT =
            lockFields("content", "stored_object", RECORD, "content", INT_ONE);
    private static final byte[][] RESULT =
            lockFields("result", "job_result", JOB, "result", INT_ONE, ascii("OCR"), new byte[4]);
    private static final byte[][] OUTPUT =
            lockFields("result", "job_result", JOB, "result", INT_ONE, ascii("OCR"), INT_ONE);

    private enum Kind {
        PACKET(Cross.PACKET),
        INPUT(Cross.INPUT),
        RESULT(Cross.RESULT),
        OUTPUT(Cross.OUTPUT);

        private final byte[][] fields;

        Kind(byte[][] fields) {
            this.fields = fields;
        }

        boolean isStream() {
            return this == INPUT || this == OUTPUT;
        }

        String file(String size) {
            return name().toLowerCase(java.util.Locale.ROOT) + "-" + size;
        }

        private byte[] key() throws GeneralSecurityException {
            return this == INPUT ? DATA_BYTES : answerKey(name());
        }

        byte[] lock(byte[] receiver, byte[] content) throws GeneralSecurityException, IOException {
            byte[] data = enc(fields);
            return switch (this) {
                case PACKET -> Suite1.seal(receiver, content, data);
                case RESULT -> Suite1.lock(key(), content, data);
                case INPUT, OUTPUT -> Suite1.lockStream(key(), content, data);
            };
        }

        byte[] open(Suite1.KeyPair pair, byte[] value, byte[] data)
                throws GeneralSecurityException, Suite1.NotOpened {
            return this == PACKET ? Suite1.unseal(pair, value, data) : openWith(key(), value, data);
        }

        byte[] openWith(byte[] key, byte[] value, byte[] data)
                throws GeneralSecurityException, Suite1.NotOpened {
            return isStream()
                    ? Suite1.openStream(key, value, data)
                    : Suite1.open(key, value, data);
        }
    }

    private Cross() {}

    public static void main(String[] args) throws GeneralSecurityException, IOException {
        Suite1.register();
        printVersions();
        Path first = Path.of(args[1]);
        switch (args[0]) {
            case "keys" -> keys(first);
            case "make" -> make(first, Path.of(args[2]));
            case "check" -> check(first, Path.of(args[2]));
            case "vectors" -> vectors(first, Path.of(args[2]), Path.of(args[3]));
            default -> throw new IllegalArgumentException("keys, make, check or vectors");
        }
    }

    private static void printVersions() {
        StringBuilder text = new StringBuilder("Java " + System.getProperty("java.vm.version"));
        for (String entry :
                System.getProperty("java.class.path").split(File.pathSeparator)) {
            text.append(", ").append(Path.of(entry).getFileName());
        }
        System.out.println(text);
    }

    private static void keys(Path own) throws GeneralSecurityException, IOException {
        Files.createDirectory(own);
        Suite1.KeyPair pair = Suite1.newKeyPair();
        Files.write(own.resolve("private"), pair.privateKey());
        Files.write(own.resolve("public"), pair.publicKey());
        System.out.printf(
                "java key pair: private %d bytes, public %d bytes%n",
                pair.privateKey().length, pair.publicKey().length);
    }

    private static Suite1.KeyPair pair(Path folder) throws IOException {
        return new Suite1.KeyPair(
                Files.readAllBytes(folder.resolve("private")),
                Files.readAllBytes(folder.resolve("public")));
    }

    private static void make(Path own, Path other) throws GeneralSecurityException, IOException {
        byte[] receiver = Files.readAllBytes(other.resolve("public"));
        for (Kind kind : Kind.values()) {
            for (Map.Entry<String, Integer> size : SIZES.entrySet()) {
                byte[] value = kind.lock(receiver, content(size.getValue()));
                Files.write(own.resolve(kind.file(size.getKey())), value);
            }
        }
        System.out.printf("java made %d kinds with %d sizes%n", Kind.values().length, SIZES.size());
    }

    /** The three kinds of checks must see a planted fault. */
    private static void control() throws GeneralSecurityException {
        Checks planted = new Checks();
        byte[] data = ascii("TEST-data");
        byte[] good = Suite1.lock(DATA_BYTES, ascii("TEST-content"), data);
        planted.same("same", ascii("a"), ascii("b"));
        planted.opens(
                "opens",
                ascii("TEST-content"),
                () -> Suite1.open(DATA_BYTES, change(good, 20), data));
        planted.refused("refused", () -> Suite1.open(DATA_BYTES, good, data));
        if (planted.passed() != 0 || planted.failures() != 3) {
            throw new IllegalStateException("java: a planted fault was not found");
        }
        System.out.println("java control: 3 of 3 planted faults found");
    }

    private static void check(Path own, Path other) throws GeneralSecurityException, IOException {
        control();
        Checks checks = new Checks();
        Suite1.KeyPair pair = pair(own);
        for (Kind kind : Kind.values()) {
            int before = checks.passed();
            for (Map.Entry<String, Integer> size : SIZES.entrySet()) {
                byte[] value = Files.readAllBytes(other.resolve(kind.file(size.getKey())));
                String title = kind + " " + size.getKey();
                checkValue(checks, kind, title, size.getValue(), value, pair, pair(other));
            }
            if (kind.isStream()) {
                byte[] value = Files.readAllBytes(other.resolve(kind.file("3-parts")));
                byte[] swapped = value.clone();
                int second = 2 + Suite1.PART;
                int third = second + Suite1.PART;
                System.arraycopy(value, third, swapped, second, Suite1.PART);
                System.arraycopy(value, second, swapped, third, Suite1.PART);
                checks.refused(
                        kind + ": two parts swapped",
                        () -> kind.open(pair, swapped, enc(kind.fields)));
            }
            System.out.printf(
                    "java opens %s of python: %d sizes, %d checks passed%n",
                    kind, SIZES.size(), checks.passed() - before);
        }
        // The raw private key of the other side also works after an import here.
        byte[] madeHere = Files.readAllBytes(own.resolve(Kind.PACKET.file("1-part")));
        checks.opens(
                "import of a raw private key",
                content(Suite1.FIRST_PART),
                () -> Suite1.unseal(pair(other), madeHere, enc(PACKET)));
        checks.that(
                "import of a pair that does not fit",
                mixedPairRefused(pair.privateKey(), pair(other).publicKey()));
        facts(other);
        checks.end("check");
    }

    private static void checkValue(
            Checks checks,
            Kind kind,
            String title,
            int size,
            byte[] value,
            Suite1.KeyPair pair,
            Suite1.KeyPair wrongPair)
            throws GeneralSecurityException {
        byte[] data = enc(kind.fields);
        long expected =
                switch (kind) {
                    case PACKET -> size + 50L;
                    case RESULT -> size + 30L;
                    case INPUT, OUTPUT -> Suite1.streamSize(size);
                };
        checks.that(title + ": size", value.length == expected);
        checks.opens(title + ": opens", content(size), () -> kind.open(pair, value, data));
        for (int place : places(kind, value.length)) {
            checks.refused(
                    title + ": byte " + place, () -> kind.open(pair, change(value, place), data));
        }
        for (int cut : cuts(kind, value.length)) {
            checks.refused(
                    title + ": cut to " + cut,
                    () -> kind.open(pair, Arrays.copyOf(value, cut), data));
        }
        for (int more : new int[] {1, 16, 200_000, Suite1.PART}) {
            byte[] longer = Arrays.copyOf(value, value.length + more);
            checks.refused(title + ": " + more + " more", () -> kind.open(pair, longer, data));
        }
        for (int i = 0; i < kind.fields.length; i++) {
            byte[][] fields = kind.fields.clone();
            fields[i] = change(fields[i], fields[i].length - 1);
            checks.refused(title + ": field " + i, () -> kind.open(pair, value, enc(fields)));
        }
        checks.refused(
                title + ": wrong key",
                () ->
                        kind == Kind.PACKET
                                ? kind.open(wrongPair, value, data)
                                : kind.openWith(change(kind.key(), 31), value, data));
    }

    /** Small values: every byte. Large ones: all of the head, and three places in each part. */
    private static Iterable<Integer> places(Kind kind, int size) {
        TreeSet<Integer> found = new TreeSet<>();
        for (int place = 0; place < (size < 1000 ? size : 64); place++) {
            found.add(place);
        }
        if (size >= 1000) {
            found.addAll(List.of(size - 1, size - 16, size - 17));
            if (kind.isStream()) {
                for (int start = 2; start < size; start += Suite1.PART) {
                    int end = Math.min(start + Suite1.PART, size);
                    found.addAll(List.of(start, (start + end) / 2, end - 17, end - 1));
                }
            } else {
                found.addAll(List.of(size / 4, size / 2, size / 4 * 3));
            }
        }
        return found;
    }

    private static List<Integer> cuts(Kind kind, int size) {
        List<Integer> found = new ArrayList<>();
        if (size >= 1000) {
            found.addAll(List.of(size - 1, size - 16));
        } else {
            for (int cut = 0; cut < size; cut++) {
                found.add(cut);
            }
        }
        if (kind.isStream()) {
            for (int cut = 2 + Suite1.PART; cut < size; cut += Suite1.PART) {
                found.add(cut);
            }
        }
        return found;
    }

    private static boolean mixedPairRefused(byte[] privateKey, byte[] publicKey) {
        try {
            Suite1.opener(new Suite1.KeyPair(privateKey, publicKey));
            return false;
        } catch (GeneralSecurityException e) {
            System.out.println("java fact: a pair that does not fit: " + e.getMessage());
            return true;
        }
    }

    /** What Tink does without the helper of Suite1. Printed, and compared by a person. */
    private static void facts(Path other) throws GeneralSecurityException, IOException {
        byte[] data = enc(INPUT);
        for (String name : List.of("1-byte", "1-part", "3-parts")) {
            byte[] value = Files.readAllBytes(other.resolve(Kind.INPUT.file(name)));
            byte[] longer = Arrays.copyOfRange(value, 2, value.length + 1);
            InputStream source = new ByteArrayInputStream(longer);
            try (InputStream stream =
                    Suite1.streaming(DATA_BYTES).newDecryptingStream(source, data)) {
                boolean same = Arrays.equals(content(SIZES.get(name)), stream.readAllBytes());
                System.out.printf(
                        "java fact: Tink alone, %s, one byte added: ACCEPTED, content the same: %s%n",
                        name, same);
            } catch (IOException e) {
                System.out.printf("java fact: Tink alone, %s, one byte added: refused%n", name);
            }
        }

        byte[] value = Files.readAllBytes(other.resolve(Kind.INPUT.file("3-parts")));
        ByteArrayOutputStream given = new ByteArrayOutputStream();
        try {
            Suite1.openStream(DATA_BYTES, change(value, value.length - 1), data, given);
        } catch (Suite1.NotOpened e) {
            System.out.printf(
                    "java fact: 3 parts, last byte changed: %d good bytes given out before the"
                            + " refusal%n",
                    given.size());
        }

        ByteArrayOutputStream kept = new ByteArrayOutputStream();
        try (OutputStream stream = Suite1.streaming(DATA_BYTES).newEncryptingStream(kept, data)) {
            stream.write(content(1000));
            throw new IOException("TEST-source failed");
        } catch (IOException e) {
            // The planted fault. "try" closed the stream.
        }
        InputStream source = new ByteArrayInputStream(kept.toByteArray());
        try (InputStream stream = Suite1.streaming(DATA_BYTES).newDecryptingStream(source, data)) {
            System.out.printf(
                    "java fact: Tink alone, source failed after 1000 bytes: opens as %d bytes%n",
                    stream.readAllBytes().length);
        } catch (IOException e) {
            System.out.println(
                    "java fact: Tink alone, source failed after 1000 bytes: does not open");
        }
        times(data);
    }

    private static void times(byte[] data) throws GeneralSecurityException, IOException {
        byte[] text = content(SIZES.get("3-parts"));
        Suite1.KeyPair pair = Suite1.newKeyPair();
        byte[] locked = Suite1.lockStream(DATA_BYTES, text, data);
        byte[] sealed = Suite1.seal(pair.publicKey(), text, data);
        time("lock stream", () -> Suite1.lockStream(DATA_BYTES, text, data));
        time("open stream", () -> Suite1.openStream(DATA_BYTES, locked, data));
        time("seal", () -> Suite1.seal(pair.publicKey(), text, data));
        time("unseal", () -> Suite1.unseal(pair, sealed, data));
    }

    private static void time(String title, Checks.Attempt work) {
        double[] times = new double[21];
        for (int i = 0; i < times.length; i++) {
            long start = System.nanoTime();
            try {
                work.run();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            times[i] = (System.nanoTime() - start) / 1e6;
        }
        Arrays.sort(times);
        System.out.printf(
                "java time: %s, 3 parts, middle of 21 runs: %.1f ms%n", title, times[10]);
    }

    // --- Fixed values

    private static void vectors(Path spec, Path rfc, Path out)
            throws GeneralSecurityException, IOException {
        control();
        Checks checks = new Checks();
        ownValues(checks, spec);
        Rfc9180.check(checks, rfc, out);
        checks.end("vectors");
    }

    /** The rows of part 01, section 21.2. The values stay in their one home. */
    private static Map<String, byte[]> specValues(Path spec) throws IOException {
        Pattern row = Pattern.compile("(?m)^\\| (V\\d+[a-c]?) \\|.*\\| `([0-9a-f]{64,})` \\|$");
        Map<String, byte[]> values = new LinkedHashMap<>();
        Matcher matcher = row.matcher(Files.readString(spec));
        while (matcher.find()) {
            values.put(matcher.group(1), HexFormat.of().parseHex(matcher.group(2)));
        }
        return values;
    }

    private static void ownValues(Checks checks, Path spec)
            throws GeneralSecurityException, IOException {
        Map<String, byte[]> values = specValues(spec);
        checks.same("V9a", values.get("V9a"), answerKey("RESULT"));
        checks.same("V9b", values.get("V9b"), answerKey("OUTPUT"));
        byte[] method =
                enc(ascii("docvault/v1/seal/method"), ONE, ONE, VAULT, METHOD, INT_ONE);
        Suite1.KeyPair pair = new Suite1.KeyPair(values.get("V3b"), values.get("V3c"));
        byte[] dataKey =
                enc(lockFields("data-key", "upload", RECORD, "content", INT_ONE, INT_ONE));
        byte[] text = enc(lockFields("content", "upload", RECORD, "content", INT_ONE));
        byte[] content = ascii("TEST-content");
        fixed(checks, "V4", values, VAULT_BYTES, value -> Suite1.unseal(pair, value, method));
        fixed(checks, "V5", values, DATA_BYTES, value -> Suite1.open(VAULT_BYTES, value, dataKey));
        fixed(checks, "V6", values, content, value -> Suite1.open(DATA_BYTES, value, text));
        fixed(
                checks,
                "V11",
                values,
                content,
                value -> Suite1.openStream(DATA_BYTES, value, enc(INPUT)));
    }

    private interface Opener {
        byte[] open(byte[] value) throws GeneralSecurityException, Suite1.NotOpened;
    }

    private static void fixed(
            Checks checks, String name, Map<String, byte[]> values, byte[] expected, Opener opener) {
        byte[] value = values.get(name);
        int before = checks.failures();
        checks.opens(name, expected, () -> opener.open(value));
        for (int i = 0; i < value.length; i++) {
            int place = i;
            checks.refused(name + ": byte " + i, () -> opener.open(change(value, place)));
        }
        if (checks.failures() == before) {
            System.out.printf(
                    "java %s: opens, and each of %d changed bytes is refused%n",
                    name, value.length);
        }
    }

    // --- Bytes

    /** Part 01, section 4. The label is the first field. */
    private static byte[] enc(byte[]... fields) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] field : fields) {
            out.write(field.length >> 8);
            out.write(field.length);
            out.writeBytes(field);
        }
        return out.toByteArray();
    }

    private static byte[][] lockFields(
            String label, String recordType, byte[] record, String part, byte[]... more) {
        List<byte[]> fields = new ArrayList<>();
        fields.add(ascii("docvault/v1/lock/" + label));
        fields.addAll(List.of(ONE, ONE, VAULT, ascii(recordType), record, ascii(part)));
        fields.addAll(List.of(more));
        return fields.toArray(new byte[0][]);
    }

    private static byte[] answerKey(String use) throws GeneralSecurityException {
        byte[] info = enc(ascii("docvault/v1/result-key"), JOB, INT_ONE, ascii(use));
        return Rfc9180.hkdf(RESULT_SECRET, info);
    }

    private static byte[] id(int number) {
        return ByteBuffer.allocate(16).putInt(8, 0x80000000).putShort(6, (short) 0x4000)
                .putInt(12, number).array();
    }

    private static byte[] counting(int first) {
        byte[] bytes = new byte[32];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) (first + i);
        }
        return bytes;
    }

    /** Each place has another text, so swapped bytes are seen. */
    private static byte[] content(int size) {
        StringBuilder text = new StringBuilder(size + 15);
        for (int number = 0; text.length() < size; number++) {
            String digits = Integer.toString(number);
            text.append("TEST-").append("0".repeat(9 - digits.length())).append(digits).append(';');
        }
        return Arrays.copyOf(text.toString().getBytes(StandardCharsets.US_ASCII), size);
    }

    private static byte[] change(byte[] value, int place) {
        byte[] changed = value.clone();
        changed[place] ^= 1;
        return changed;
    }

    private static byte[] ascii(String text) {
        return Rfc9180.ascii(text);
    }
}
