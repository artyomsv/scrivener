package docvault.service.search;

import static docvault.service.search.TestIndexes.document;
import static docvault.service.search.TestIndexes.page;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordingFile;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.store.ByteBuffersDataOutput;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The index writes no file and takes its memory in small blocks (docs/spec/05, section 14). */
@Covers("NFR-01")
class IndexOnlyInMemoryTest {

    private static final int LARGEST_BLOCK = 256 * 1024;

    @TempDir private Path folder;

    @FunctionalInterface
    private interface Work {
        void run() throws IOException;
    }

    /** With merges, because a merge is the likely place for a temporary file. */
    @Test
    void noFileIsWrittenAlsoNotByAMerge() throws IOException {
        Set<String> written =
                filesOfLucene(() -> {
                    VaultIndex index = VaultIndex.open();
                    try {
                        int updates = 0;
                        while (updates < 30 || segments(index) >= updates) {
                            assertTrue(updates < 1000, "no merge came");
                            CatalogueEntry document = document("TEST-" + updates);
                            index.update(
                                    List.of(document), List.of(page(document, 1, "TEST Seite")));
                            updates++;
                        }
                    } finally {
                        index.drop();
                    }
                });

        assertEquals(Set.of(), written);
    }

    private static int segments(VaultIndex index) {
        return index.search((searcher, analyzer) -> searcher.getIndexReader().leaves().size());
    }

    /** The planted fault of the test above. */
    @Test
    void aFileOfLuceneIsSeen() throws IOException {
        Path index = folder.resolve("TEST-index");

        Set<String> written =
                filesOfLucene(() -> {
                    try (Directory disk = FSDirectory.open(index);
                            IndexWriter writer = new IndexWriter(disk, new IndexWriterConfig())) {
                        writer.addDocument(new Document());
                    }
                });

        assertFalse(written.isEmpty());
        assertTrue(written.stream().allMatch(file -> file.startsWith(index.toString())));
    }

    /** What Java itself reports about each write to a file, only for the code of Lucene. */
    private Set<String> filesOfLucene(Work work) throws IOException {
        Path events = folder.resolve("TEST-events.jfr");
        try (Recording recording = new Recording()) {
            // Newer versions of Java leave out events when there are many.
            recording
                    .enable("jdk.FileWrite")
                    .withoutThreshold()
                    .withStackTrace()
                    .with("throttle", "off");
            recording.start();
            work.run();
            recording.stop();
            recording.dump(events);
        }
        return RecordingFile.readAllEvents(events).stream()
                .filter(event -> event.getEventType().getName().equals("jdk.FileWrite"))
                .filter(IndexOnlyInMemoryTest::isFromLucene)
                .map(event -> event.getString("path"))
                .collect(Collectors.toSet());
    }

    private static boolean isFromLucene(RecordedEvent event) {
        return event.getStackTrace() != null
                && event.getStackTrace().getFrames().stream()
                        .map(frame -> frame.getMethod().getType().getName())
                        .anyMatch(name -> name.startsWith("org.apache.lucene."));
    }

    /** The size of a full index was measured with these blocks (section 14.7). */
    @Test
    void aLargeFileHasSmallBlocks() {
        assertEquals(LARGEST_BLOCK, largestBlock(LuceneIndex.newFile()));
        assertTrue(largestBlock(new ByteBuffersDataOutput()) > LARGEST_BLOCK, "proves nothing");
    }

    private static int largestBlock(ByteBuffersDataOutput file) {
        byte[] part = new byte[1024 * 1024];
        for (int count = 0; count < 32; count++) {
            file.writeBytes(part, 0, part.length);
        }
        return file.toBufferList().stream().mapToInt(ByteBuffer::capacity).max().orElseThrow();
    }
}
