package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-40: the search index of a vault is only in memory (part 05, section 14.1). Its files hold
 * the text of all papers, so product code names no class of Lucene that writes to a disk.
 */
class IndexOnlyInMemoryRuleTest extends ArchitectureTest {

    private static final String LUCENE = "\\borg\\.apache\\.lucene\\.";

    /**
     * All that product code may name of the package of the directories. So a new class that writes
     * to a disk is found too. The names for input and output only move bytes of such a directory.
     */
    private static final String PERMITTED_IN_STORE =
            "(?:AlreadyClosedException|ByteBuffersDataInput|ByteBuffersDataOutput"
                    + "|ByteBuffersDirectory|ChecksumIndexInput|Directory|IOContext|IndexInput"
                    + "|IndexOutput|SingleInstanceLockFactory)\\b";

    private static final List<String> FORBIDDEN =
            List.of(
                    LUCENE + "store\\.(?!" + PERMITTED_IN_STORE + ")",
                    // They hide a name
                    LUCENE + "(?:\\w+\\.)*\\*",
                    "\\bimport\\s+module\\s+org\\.apache\\.lucene\\b",
                    // Programs and dictionaries with files of their own
                    LUCENE + "index\\.(?:CheckIndex|IndexUpgrader)\\b",
                    LUCENE + "util\\.(?:CommandLineUtil\\b|fst\\.)",
                    LUCENE + "analysis\\.(?:hunspell|morph)\\.",
                    // The same classes without their package
                    "\\b(?:\\w*FS|MMap|NRTCaching|FileSwitch)Directory\\b",
                    "\\b\\w*FSLockFactory\\b");

    private static final Pattern DISK = Pattern.compile(String.join("|", FORBIDDEN));

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-40",
                IndexOnlyInMemoryRuleTest::check,
                List.of(
                        fault("import org.apache.lucene.store.FSDirectory;"),
                        fault("import org.apache.lucene.store.MMapDirectory;"),
                        fault("import org.apache.lucene.store.NIOFSDirectory;"),
                        fault("import org.apache.lucene.store.NRTCachingDirectory;"),
                        fault("import org.apache.lucene.store.FileSwitchDirectory;"),
                        fault("import org.apache.lucene.store.NativeFSLockFactory;"),
                        fault("import org.apache.lucene.store.SimpleFSLockFactory;"),
                        fault("import org.apache.lucene.store.OutputStreamIndexOutput;"),
                        fault("import org.apache.lucene.store.TestDirectory;"),
                        fault("import org.apache.lucene.store.*;"),
                        fault("import static org.apache.lucene.store.FSDirectory.open;"),
                        fault("import module org.apache.lucene.core;"),
                        fault("import org.apache.lucene.index.IndexUpgrader;"),
                        fault("import org.apache.lucene.index.CheckIndex;"),
                        fault("import org.apache.lucene.util.CommandLineUtil;"),
                        fault("import org.apache.lucene.util.fst.FST;"),
                        fault("import org.apache.lucene.analysis.hunspell.Dictionary;"),
                        fault("class A { Object a = FSDirectory.open(b); }"),
                        fault("class A { org.apache.lucene.store.MMapDirectory a; }"),
                        fault("class A { String a = \"org.apache.lucene.store.FSDirectory\"; }"),
                        new PlantedFault(
                                "text-index/src/main/java/docvault/text/TestA.java",
                                "import org.apache.lucene.store.FSDirectory;\n")),
                List.of());
    }

    private static PlantedFault fault(String code) {
        return new PlantedFault(
                "vault-service/src/main/java/docvault/service/search/TestA.java", code + "\n");
    }

    @Test
    void theIndexInMemoryAndATestAreNoFault() {
        String memory =
                Stream.of(
                                "index.IndexWriter",
                                "search.SearcherManager",
                                "store.ByteBuffersDataOutput",
                                "store.ByteBuffersDirectory",
                                "store.Directory",
                                "store.SingleInstanceLockFactory",
                                "util.BytesRef")
                        .map(name -> "import org.apache.lucene." + name + ";\n")
                        .reduce("", String::concat);
        Repository repository =
                Repository.empty()
                        .with("TEST-module/src/main/java/A.java", memory)
                        .with("TEST-module/src/main/java/B.java", "// No FSDirectory\nclass B {}\n")
                        .with(
                                "TEST-module/src/test/java/C.java",
                                "import org.apache.lucene.store.FSDirectory;\n");

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<String> product =
                repository.pathsEndingWith(".java", ".kt").stream()
                        .filter(path -> path.contains("/src/main/"))
                        .toList();
        return repository.find(DISK, product);
    }
}
