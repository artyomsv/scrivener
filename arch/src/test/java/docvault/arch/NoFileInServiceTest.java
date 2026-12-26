package docvault.arch;

import java.util.List;
import java.util.regex.Pattern;

/**
 * T-ARC-12: vault-service writes no file and takes no multipart body. So a readable document of a
 * user cannot come to a disk: not from our code, and not from Quarkus, which writes the parts of
 * such a body to a folder.
 */
@Covers("FR-21")
class NoFileInServiceTest extends ArchitectureTest {

    private static final String FOLDER = "vault-service/src/main/";

    private static final Pattern FILE_OR_MULTIPART =
            Pattern.compile(
                    "(?i:multipart)|\\bRestForm\\b|\\bFileUpload\\b"
                            + "|\\bcreateTemp(?:File|Directory)\\b"
                            + "|\\bFile(?:OutputStream|Writer|Channel)\\b"
                            + "|\\bPrint(?:Writer|Stream)\\b"
                            + "|\\bRandomAccessFile\\b|\\bjava\\.io\\.File\\b"
                            + "|\\bFiles\\s*\\.\\s*(?:write|copy|move|create)"
                            + "|\\bnew(?:OutputStream|BufferedWriter|ByteChannel)\\b");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-12",
                NoFileInServiceTest::check,
                List.of(
                        fault("import org.jboss.resteasy.reactive.RestForm;"),
                        fault("import org.jboss.resteasy.reactive.multipart.FileUpload;"),
                        fault("class A { void a(FileUpload b) {} }"),
                        fault("@Consumes(MediaType.MULTIPART_FORM_DATA) class A {}"),
                        fault("class A { Object a = client.createMultipartUpload(b); }"),
                        fault("class A { Path a = Files.createTempFile(\"TEST-\", \"\"); }"),
                        fault("class A { File a = File.createTempFile(\"TEST-\", \"\"); }"),
                        fault("class A { Path a = Files.createTempDirectory(\"TEST-\"); }"),
                        fault("class A { Object a = new FileOutputStream(b); }"),
                        fault("class A { Object a = new FileWriter(b); }"),
                        fault("class A { Object a = new PrintWriter(\"TEST-\"); }"),
                        fault("class A { Object a = new PrintStream(\"TEST-\"); }"),
                        fault("class A { Object a = new RandomAccessFile(b, \"rw\"); }"),
                        fault("class A { Object a = FileChannel.open(b); }"),
                        fault("import java.io.File;"),
                        fault("class A { void a() { Files.write(b, c); } }"),
                        fault("class A { void a() { Files.writeString(b, \"TEST-\"); } }"),
                        fault("class A { void a() { Files.copy(b, c); } }"),
                        fault("class A { Object a = Files.newOutputStream(b); }"),
                        fault("class A { Object a = Files.newBufferedWriter(b); }"),
                        fault("class A { Object a = Files.newByteChannel(b); }"),
                        new PlantedFault(
                                FOLDER + "resources/TEST.yml",
                                "quarkus: { rest: { multipart: { input-part: TEST } } }\n")),
                List.of());
    }

    private static List<Finding> check(Repository repository) {
        List<String> service =
                repository.pathsEndingWith(".java", ".yml", ".yaml", ".properties").stream()
                        .filter(path -> path.startsWith(FOLDER))
                        .toList();
        return repository.find(FILE_OR_MULTIPART, service);
    }

    private static PlantedFault fault(String code) {
        return new PlantedFault(FOLDER + "java/docvault/service/test/A.java", code + "\n");
    }
}
