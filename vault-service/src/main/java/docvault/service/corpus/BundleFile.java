package docvault.service.corpus;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import docvault.service.corpus.BundleRefusedException.Reason;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.zip.Deflater;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * The compressed file of a {@link ReleaseBundle} (docs/spec/06, section 16.5). The same bundle
 * gives the same bytes.
 *
 * @param maxBytes of the file
 * @param maxTextBytes of the JSON text in it
 */
record BundleFile(int maxBytes, int maxTextBytes) {

    /** Both numbers are targets (T). */
    static final BundleFile FORM = new BundleFile(30_000_000, 150_000_000);

    private static final JsonMapper JSON =
            JsonMapper.builder()
                    .addModules(new Jdk8Module(), new JavaTimeModule())
                    .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .enable(
                            DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                            DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                            DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                    .defaultPropertyInclusion(
                            JsonInclude.Value.construct(
                                    JsonInclude.Include.NON_ABSENT, JsonInclude.Include.ALWAYS))
                    .build();

    byte[] write(ReleaseBundle bundle) {
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        try (OutputStream text =
                new LimitedOutput(new Gzip(new LimitedOutput(file, maxBytes)), maxTextBytes)) {
            JSON.writeValue(text, bundle);
        } catch (TooLarge e) {
            throw new BundleRefusedException(Reason.TOO_LARGE);
        } catch (IOException e) {
            throw new IllegalStateException("A bundle has no JSON form", e);
        }
        return file.toByteArray();
    }

    /** The hash comes first, so a changed file is never unpacked. */
    ReleaseBundle read(byte[] file, byte[] sha256) {
        if (!MessageDigest.isEqual(sha256, sha256(file))) {
            throw new BundleRefusedException(Reason.DAMAGED);
        }
        try (InputStream text =
                new LimitedInput(
                        new GZIPInputStream(new ByteArrayInputStream(file)), maxTextBytes)) {
            ReleaseBundle bundle = JSON.readValue(text, ReleaseBundle.class);
            if (bundle != null) {
                return bundle;
            }
        } catch (TooLarge e) {
            throw new BundleRefusedException(Reason.TOO_LARGE);
        } catch (IOException e) {
            throw new BundleRefusedException(Reason.DAMAGED);
        }
        throw new BundleRefusedException(Reason.DAMAGED);
    }

    static byte[] sha256(byte[] file) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(file);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("This Java has no SHA-256", e);
        }
    }

    /** Java writes no time and no file name into the head. The level must not change by itself. */
    private static final class Gzip extends GZIPOutputStream {

        Gzip(OutputStream out) throws IOException {
            super(out);
            def.setLevel(Deflater.BEST_COMPRESSION);
        }
    }

    /** An IOException, because Jackson puts each other fault into one of its own. */
    private static final class TooLarge extends IOException {
        private static final long serialVersionUID = 1L;
    }

    private static final class LimitedOutput extends OutputStream {

        private final OutputStream out;
        private long left;

        LimitedOutput(OutputStream out, long max) {
            this.out = out;
            left = max;
        }

        @Override
        public void write(int value) throws IOException {
            take(1);
            out.write(value);
        }

        @Override
        public void write(byte[] bytes, int start, int length) throws IOException {
            take(length);
            out.write(bytes, start, length);
        }

        private void take(int length) throws TooLarge {
            left -= length;
            if (left < 0) {
                throw new TooLarge();
            }
        }

        @Override
        public void close() throws IOException {
            out.close();
        }
    }

    private static final class LimitedInput extends InputStream {

        private final InputStream in;
        private long left;

        LimitedInput(InputStream in, long max) {
            this.in = in;
            left = max;
        }

        @Override
        public int read() throws IOException {
            int value = in.read();
            take(value < 0 ? 0 : 1);
            return value;
        }

        @Override
        public int read(byte[] bytes, int start, int length) throws IOException {
            int count = in.read(bytes, start, length);
            take(Math.max(count, 0));
            return count;
        }

        private void take(int count) throws TooLarge {
            left -= count;
            if (left < 0) {
                throw new TooLarge();
            }
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }
}
