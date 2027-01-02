package docvault.service.export;

import java.io.IOException;

/** A file of a part that is no original. It writes itself into the ZIP once. */
interface PartFile {

    void writeTo(PartZip zip) throws IOException;
}
