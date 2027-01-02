package docvault.service.export;

import java.io.IOException;
import java.util.List;

/** A file that is in the memory until its turn comes. */
// holds content
record ReadyFile(String path, List<byte[]> pieces) implements PartFile {

    @Override
    public void writeTo(PartZip zip) throws IOException {
        zip.begin(path);
        for (byte[] piece : pieces) {
            zip.write(piece, piece.length);
        }
        zip.end();
    }

    @Override
    public String toString() {
        return "ReadyFile[pieces " + pieces.size() + "]";
    }
}
