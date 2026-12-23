import com.google.crypto.tink.InsecureSecretKeyAccess;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.RegistryConfiguration;
import com.google.crypto.tink.StreamingAead;
import com.google.crypto.tink.TinkProtoKeysetFormat;
import com.google.crypto.tink.streamingaead.PredefinedStreamingAeadParameters;
import com.google.crypto.tink.streamingaead.StreamingAeadConfig;
import com.google.gson.Gson;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.IOContext;
import org.apache.lucene.store.IndexInput;
import org.apache.lucene.store.IndexOutput;

/** The locked copy of part 05, section 14.4, with the frame of part 02, section 11. A folder stands for S3. */
final class Sealed {
    private static final int BUFFER = 1 << 16;

    record Entry(String name, String object, long bytes, String sha256) {}

    record Snapshot(List<Entry> files) {}

    private final Path folder;
    private final StreamingAead lock;

    private Sealed(Path folder, KeysetHandle key) throws GeneralSecurityException {
        this.folder = folder;
        this.lock = key.getPrimitive(RegistryConfiguration.get(), StreamingAead.class);
    }

    /** The key file is only for these made pages: a second process has to open the files. */
    static Sealed create(Path folder) throws GeneralSecurityException, IOException {
        StreamingAeadConfig.register();
        Files.createDirectories(folder);
        KeysetHandle key = KeysetHandle.generateNew(PredefinedStreamingAeadParameters.AES256_GCM_HKDF_1MB);
        Files.write(folder.resolve("TEST-key"), TinkProtoKeysetFormat.serializeKeyset(key, InsecureSecretKeyAccess.get()));
        return new Sealed(folder, key);
    }

    static Sealed existing(Path folder) throws GeneralSecurityException, IOException {
        StreamingAeadConfig.register();
        byte[] key = Files.readAllBytes(folder.resolve("TEST-key"));
        return new Sealed(folder, TinkProtoKeysetFormat.parseKeyset(key, InsecureSecretKeyAccess.get()));
    }

    static long paddedLength(long length) {
        if (length <= 256) {
            return 256;
        }
        int exponent = 63 - Long.numberOfLeadingZeros(length);
        int bits = 32 - Integer.numberOfLeadingZeros(exponent);
        long mask = (1L << (exponent - bits)) - 1;
        return (length + mask) & ~mask;
    }

    /** Returns the size of all locked files. */
    long save(Directory index) throws GeneralSecurityException, IOException {
        List<Entry> entries = new ArrayList<>();
        long total = 0;
        for (String name : index.listAll()) {
            if (name.equals("write.lock")) {
                continue;
            }
            String object = "object-" + entries.size();
            try (IndexInput in = index.openInput(name, IOContext.READONCE)) {
                String hash = write(object, new LuceneStream(in), in.length());
                entries.add(new Entry(name, object, in.length(), hash));
            }
            total += Files.size(folder.resolve(object));
        }
        byte[] list = new Gson().toJson(new Snapshot(entries)).getBytes(StandardCharsets.UTF_8);
        write("list", new java.io.ByteArrayInputStream(list), list.length);
        return total + Files.size(folder.resolve("list"));
    }

    private String write(String object, InputStream in, long length) throws GeneralSecurityException, IOException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (OutputStream file = Files.newOutputStream(folder.resolve(object));
                DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                        lock.newEncryptingStream(file, object.getBytes(StandardCharsets.UTF_8)), BUFFER))) {
            out.writeLong(length);
            byte[] buffer = new byte[BUFFER];
            for (int read = in.read(buffer); read > 0; read = in.read(buffer)) {
                digest.update(buffer, 0, read);
                out.write(buffer, 0, read);
            }
            for (long rest = paddedLength(length + 8) - length - 8; rest > 0; rest -= Math.min(rest, BUFFER)) {
                out.write(new byte[(int) Math.min(rest, BUFFER)]);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /** Opens and checks all files, 4 at a time. */
    void load(Directory index) throws Exception {
        List<Entry> entries;
        try (DataInputStream in = open("list")) {
            byte[] list = in.readNBytes(Math.toIntExact(in.readLong()));
            entries = new Gson().fromJson(new String(list, StandardCharsets.UTF_8), Snapshot.class).files();
        }
        try (ExecutorService threads = Executors.newFixedThreadPool(4)) {
            List<Future<?>> work = new ArrayList<>();
            for (Entry entry : entries) {
                work.add(threads.submit(() -> {
                    read(entry, index);
                    return null;
                }));
            }
            for (Future<?> one : work) {
                one.get();
            }
        }
    }

    private DataInputStream open(String object) throws GeneralSecurityException, IOException {
        return new DataInputStream(lock.newDecryptingStream(
                Files.newInputStream(folder.resolve(object)), object.getBytes(StandardCharsets.UTF_8)));
    }

    private void read(Entry entry, Directory index) throws GeneralSecurityException, IOException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (DataInputStream in = open(entry.object());
                IndexOutput out = index.createOutput(entry.name(), IOContext.DEFAULT)) {
            long rest = in.readLong();
            if (rest != entry.bytes()) {
                throw new IOException("wrong length");
            }
            byte[] buffer = new byte[BUFFER];
            while (rest > 0) {
                int read = in.read(buffer, 0, (int) Math.min(rest, BUFFER));
                if (read < 0) {
                    throw new IOException("file too short");
                }
                digest.update(buffer, 0, read);
                out.writeBytes(buffer, 0, read);
                rest -= read;
            }
            for (int read = in.read(buffer); read > 0; read = in.read(buffer)) {
                for (int i = 0; i < read; i++) {
                    if (buffer[i] != 0) {
                        throw new IOException("wrong padding");
                    }
                }
            }
        }
        if (!HexFormat.of().formatHex(digest.digest()).equals(entry.sha256())) {
            throw new IOException("wrong hash");
        }
    }

    private static final class LuceneStream extends InputStream {
        private final IndexInput in;

        LuceneStream(IndexInput in) {
            this.in = in;
        }

        @Override
        public int read() throws IOException {
            return in.getFilePointer() == in.length() ? -1 : in.readByte() & 0xff;
        }

        @Override
        public int read(byte[] target, int offset, int length) throws IOException {
            int size = (int) Math.min(length, in.length() - in.getFilePointer());
            if (size == 0) {
                return -1;
            }
            in.readBytes(target, offset, size);
            return size;
        }
    }
}
