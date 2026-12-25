package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-35: a pack is a pure function of its input. It has no input or output, no clock, no log, no
 * network, no database, no thread and no random number. So the same year always gives the same
 * answer, and a pack cannot send away what it sees.
 */
@Covers("FR-86")
class PurePackTest extends ArchitectureTest {

    /** The interface and each pack, also a later one. Their tests may read files. */
    private static final Pattern PACK =
            Pattern.compile("pack-[^/]+/src/(?!test(?:Fixtures)?/).+\\.java");

    /** All names of the JDK that a pack may use. Each other one is a finding. */
    private static final String PERMITTED =
            "(?:docvault\\.pack\\.|java\\.lang\\.Math\\.|java\\.(?:math|text|time(?:\\.\\w+)?"
                    + "|util(?:\\.(?:function|regex|stream))?)\\.[A-Z*])";

    /** An import, or a full name in the code. */
    private static final String OTHER_NAME =
            "(?<![\\w.])(?:import\\s++(?:static\\s++)?+|(?=(?:javax?|jdk|sun|com|org)\\.))(?!"
                    + PERMITTED
                    + ")\\w";

    /** Names of the permitted packages and of java.lang, which needs no import. */
    private static final List<String> WORDS =
            List.of(
                    // Input and output
                    "IO|Scanner|Formatter|Properties|ResourceBundle|getResource\\w*",
                    "printStackTrace|ServiceLoader|\\w*ClassLoader|forName|native",
                    "Integer\\.getInteger|Long\\.getLong|Boolean\\.getBoolean",
                    // Language and time zone of the computer
                    "[gs]etDefault|systemDefault",
                    // Also its clock, its log and its output
                    "System|Runtime|Process\\w*",
                    // Clock
                    "Clock|InstantSource|now|Date|Calendar|GregorianCalendar",
                    // Threads
                    "Thread\\w*|\\w*ThreadLocal|ScopedValue|Timer\\w*|parallel\\w*|synchronized",
                    // Random numbers
                    "\\w*[Rr]andom\\w*|shuffle");

    private static final Pattern FORBIDDEN =
            Pattern.compile(OTHER_NAME + "|\\b(?:" + String.join("|", WORDS) + ")\\b");

    /** At least one for each thing that a pack must not have. */
    private static final List<PlantedFault> FAULTS =
            List.of(
                    // Input and output
                    fault("import java.io.InputStream;"),
                    fault("import java.nio.file.Files;"),
                    fault("import java.util.zip.ZipFile;"),
                    fault("import module java.base;"),
                    code("java.io.File a;"),
                    code("Object a = A.class.getResourceAsStream(\"TEST-\");"),
                    code("Object a = new Scanner(b);"),
                    code("static { IO.println(); }"),
                    code("String a = System.getenv(\"TEST\");"),
                    code("Object a = Runtime.getRuntime();"),
                    code("Object a = new ProcessBuilder();"),
                    code("Object a = Locale.getDefault();"),
                    code("Object a = ZoneId.systemDefault();"),
                    // Clock
                    fault("import java.time.Clock;"),
                    fault("import static java.time.LocalDate.now;"),
                    code("Object a = LocalDate.now();"),
                    code("Supplier<Instant> a = Instant::now;"),
                    code("long a = System.nanoTime();"),
                    code("Object a = new Date();"),
                    // Log
                    fault("import java.util.logging.Logger;"),
                    fault("import org.jboss.logging.Logger;"),
                    code("Object a = org.jboss.logging.Logger.getLogger(b);"),
                    code("static { System.out.println(); }"),
                    // Network and database
                    fault("import java.net.http.HttpClient;"),
                    code("Object a = com.sun.net.httpserver.HttpServer.create();"),
                    fault("import java.sql.Connection;"),
                    fault("import javax.sql.DataSource;"),
                    // Threads
                    fault("import java.util.concurrent.Executors;"),
                    code("Object a = new Thread(b);"),
                    code("Object a = b.parallelStream();"),
                    code("synchronized void a() {}"),
                    // Random numbers
                    fault("import java.util.Random;"),
                    fault("import java.security.SecureRandom;"),
                    code("double a = Math.random();"),
                    code("Object a = UUID.randomUUID();"),
                    code("static { Collections.shuffle(b); }"),
                    // The core is no input of a pack
                    fault("import docvault.service.period.PeriodService;"),
                    // A package inside of the pack
                    new PlantedFault(
                            "pack-ch-zh-tax/src/main/java/docvault/pack/chzhtax/rules/A.java",
                            "import java.time.Clock;\n"),
                    // The interface itself and a later pack
                    new PlantedFault(
                            "pack-api/src/main/java/docvault/pack/api/A.java",
                            "import java.io.File;\n"),
                    new PlantedFault(
                            "pack-test/src/main/java/docvault/pack/test/A.java",
                            "import java.io.File;\n"));

    @Override
    Rule rule() {
        return new Rule("T-ARC-35", PurePackTest::check, FAULTS, List.of());
    }

    private static PlantedFault fault(String text) {
        return new PlantedFault(
                "pack-ch-zh-tax/src/main/java/docvault/pack/chzhtax/A.java", text + "\n");
    }

    private static PlantedFault code(String member) {
        return fault("class A {\n" + member + "\n}");
    }

    @Test
    void pureCodeIsNoFault() {
        String pure =
                """
                package docvault.pack.test;

                import static java.util.stream.Collectors.toList;

                import docvault.pack.api.Pack;
                import java.math.BigDecimal;
                import java.time.LocalDate;
                import java.time.format.DateTimeFormatter;
                import java.util.List;
                import java.util.Map.Entry;
                import java.util.function.Function;

                // No clock: LocalDate.now() is forbidden
                class A {
                    String known = "now, System and java.io.File";
                    LocalDate updated = LocalDate.of(1970, 1, 1);
                    java.util.UUID id;
                    ValueType type = ValueType.DATE;
                }
                """;
        Repository repository =
                Repository.empty()
                        .with("pack-test/src/main/java/docvault/pack/test/A.java", pure)
                        .with("pack-test/src/test/java/A.java", "import java.nio.file.Files;\n")
                        .with("pack-test/src/testFixtures/java/A.java", "import org.junit.Test;\n")
                        .with("vault-service/src/main/java/A.java", "import java.io.File;\n");

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<String> files =
                repository.paths().stream().filter(path -> PACK.matcher(path).matches()).toList();
        return repository.findOutsideTexts(FORBIDDEN, files);
    }
}
