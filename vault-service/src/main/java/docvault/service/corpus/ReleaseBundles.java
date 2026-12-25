package docvault.service.corpus;

import docvault.service.storage.ObjectName;
import docvault.service.storage.ObjectStore;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

/** The bundles of the releases in the bucket "corpus" (docs/spec/06, section 16.5). */
public final class ReleaseBundles {

    private final ObjectStore corpus;

    /** The store of the bucket "corpus". */
    public ReleaseBundles(ObjectStore corpus) {
        this.corpus = corpus;
    }

    /**
     * Where a bundle is, for the row and the signature of its release.
     *
     * @param sha256 of the stored file
     */
    @SuppressWarnings("ArrayRecordComponent") // Nobody compares these records.
    public record Stored(ObjectName object, byte[] sha256) {}

    /**
     * Stores a new file. Only its name is random.
     *
     * @throws BundleRefusedException when it is over the limit. Then nothing is stored
     */
    public Stored store(ReleaseBundle bundle) {
        byte[] file = BundleFile.FORM.write(bundle);
        ObjectName object = ObjectName.random();
        corpus.put(object, file.length, new ByteArrayInputStream(file));
        return new Stored(object, BundleFile.sha256(file));
    }

    /**
     * Reads a bundle. The caller checks the signature of the release, which holds this hash.
     *
     * @throws BundleRefusedException when the file has another hash or a wrong form
     */
    public ReleaseBundle open(ObjectName object, byte[] sha256) {
        byte[] file;
        try (InputStream stored = corpus.open(object, BundleFile.FORM.maxBytes())) {
            file = stored.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("The store gives its own faults", e);
        }
        return BundleFile.FORM.read(file, sha256);
    }
}
