import docvault.crypto.ContentPart;
import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.LockingOutput;
import docvault.crypto.NotOpened;
import docvault.crypto.OpeningInput;
import docvault.crypto.PaddingFrame;
import docvault.crypto.SealContext;
import docvault.crypto.SealKeyPair;
import docvault.crypto.StreamNotOpened;
import docvault.crypto.Suite1;
import docvault.job.contract.JobLimits;
import docvault.job.contract.JobType;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The Java side of T-CRY-03, with the code of vault-crypto and job-contract.
 * docproc/tests/test_cross.py starts it and has the other side. It writes a public key, waits for a
 * line, opens what Python made and makes the same itself. It prints what it opened.
 */
final class CrossSide {

    private static final UUID VAULT = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID JOB = UUID.fromString("00000000-0000-4000-8000-000000000004");
    private static final UUID OBJECT = UUID.fromString("00000000-0000-4000-8000-000000000003");
    private static final int ATTEMPT = 7;

    private static final SealContext PACKET = new SealContext.JobPacket(VAULT, JOB, ATTEMPT, "");
    private static final LockContext INPUT =
            new LockContext.Content(VAULT, "stored_object", OBJECT, ContentPart.CONTENT, 1);

    private final Suite1 suite = new Suite1();
    private final Path folder;
    private final TreeMap<String, String> opened = new TreeMap<>();

    private CrossSide(Path folder) {
        this.folder = folder;
    }

    public static void main(String[] words) throws Exception {
        new CrossSide(Path.of(words[0])).run();
    }

    private void run() throws Exception {
        try (SealKeyPair pair = suite.newJobKeyPair();
                KeyBytes secret = KeyBytes.copyOf(read("secret"));
                KeyBytes input = KeyBytes.copyOf(read("input-key"));
                KeyBytes result = suite.resultKey(secret, JOB, ATTEMPT);
                KeyBytes output = suite.outputKey(secret, JOB, ATTEMPT)) {
            // Python gets these two in its packet.
            write("result-key", result.copy());
            write("output-key", output.copy());
            write("java-public", pair.publicKey());
            System.out.println("ready");
            System.in.read();

            openSealed("python-packet", pair);
            openResult("python-result", result);
            write("java-packet", suite.seal(read("python-public"), read("packet"), PACKET));
            byte[] framed = PaddingFrame.wrap(read("result"));
            write("java-result", suite.lock(result, framed, result(0)));
            for (String size : List.of(Files.readString(folder.resolve("sizes")).split(" "))) {
                openStream("python-input-" + size, input, INPUT);
                openStream("python-output-" + size, output, result(1));
                lockStream(size, "java-input-", input, INPUT);
                lockStream(size, "java-output-", output, result(1));
            }
            openStream("python-damaged", input, INPUT);
        }
        opened.forEach((name, value) -> System.out.println(name + " " + value));
        System.out.println("limit-result-body " + JobLimits.MAX_RESULT_BODY_BYTES);
        System.out.println("limit-token " + JobLimits.TOKEN_LIFE.toSeconds());
    }

    private static LockContext result(int number) {
        return new LockContext.Result(VAULT, JOB, ATTEMPT, JobType.OCR.name(), number);
    }

    private void openSealed(String name, SealKeyPair pair) throws Exception {
        try {
            opened.put(name, hash(suite.unseal(pair, read(name), PACKET)));
        } catch (NotOpened e) {
            opened.put(name, e.reason().name());
        }
    }

    private void openResult(String name, KeyBytes key) throws Exception {
        try {
            opened.put(name, hash(PaddingFrame.unwrap(suite.open(key, read(name), result(0)))));
        } catch (NotOpened e) {
            opened.put(name, e.reason().name());
        }
    }

    private void openStream(String name, KeyBytes key, LockContext context) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream source = Files.newInputStream(folder.resolve(name));
                OpeningInput stream = suite.openStream(key, source, context)) {
            byte[] piece = new byte[65_536];
            for (int count = stream.read(piece); count >= 0; count = stream.read(piece)) {
                digest.update(piece, 0, count);
            }
            String hash = HexFormat.of().formatHex(digest.digest());
            opened.put(name, stream.isComplete() ? hash : "NOT_COMPLETE");
        } catch (StreamNotOpened | NotOpened e) {
            opened.put(name, "NOT_OPENED");
        }
    }

    private void lockStream(String size, String name, KeyBytes key, LockContext context)
            throws IOException {
        Path content = folder.resolve("content-" + size);
        try (OutputStream target = Files.newOutputStream(folder.resolve(name + size));
                LockingOutput stream = suite.lockStream(key, target, context)) {
            Files.copy(content, stream);
            stream.finish();
        }
    }

    private static String hash(byte[] content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    }

    private byte[] read(String name) throws IOException {
        return Files.readAllBytes(folder.resolve(name));
    }

    /** The other side never sees a half file, because it waits for the line or for the end. */
    private void write(String name, byte[] bytes) throws IOException {
        Files.write(folder.resolve(name), bytes);
    }
}
