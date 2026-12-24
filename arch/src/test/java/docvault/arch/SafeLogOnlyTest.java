package docvault.arch;

import java.util.List;
import java.util.regex.Pattern;

/**
 * T-ARC-06: only SafeLog, and GatewayLog in the gateway, write to the log or to the output. No code
 * reads the message of an exception, because it can hold content. So no message comes into a log
 * line or an answer.
 */
@Covers({"NFR-62", "NFR-66"})
class SafeLogOnlyTest extends ArchitectureTest {

    private static final Pattern LOG_OR_MESSAGE =
            Pattern.compile(
                    "System\\s*\\.\\s*(out|err|console|getLogger|Logger|\\*)|printStackTrace"
                            + "|java\\.util\\.logging|org\\.jboss\\.log|org\\.slf4j"
                            + "|org\\.apache\\.(logging|commons\\.logging|log4j)"
                            + "|io\\.quarkus\\.logging|io\\.vertx\\.[a-z.]*logging|FileDescriptor"
                            + "|get(Localized)?Message\\b");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-06",
                SafeLogOnlyTest::check,
                List.of(
                        fault("import org.jboss.logging.Logger;"),
                        fault("import java.util.logging.Logger;"),
                        fault("import org.slf4j.LoggerFactory;"),
                        fault("import io.quarkus.logging.Log;"),
                        fault("import io.vertx.core.impl.logging.Logger;"),
                        fault("import static java.lang.System.*;"),
                        fault("class A { void a() { System.out.println(0); } }"),
                        fault("class A { void a() { System.err.println(0); } }"),
                        fault("class A { Object a = System.getLogger(\"TEST-\"); }"),
                        fault("class A { void a(Exception e) { e.printStackTrace(); } }"),
                        fault("class A { void a(Exception e) { log(e.getMessage()); } }"),
                        fault(
                                "class A { Object a(Exception e) { return e.getLocalizedMessage();"
                                        + " } }"),
                        fault(
                                "class A { Function<Exception, String> a ="
                                        + " Exception::getMessage; }")),
                List.of(
                        new Allowed(
                                "vault-service/src/main/java/docvault/service/log/SafeLog.java",
                                "System.out",
                                "The one place that writes the log"),
                        new Allowed(
                                "vault-service/src/main/java/docvault/service/log/LibraryLog.java",
                                "import java.util.logging.",
                                "It takes the records of the libraries and drops their messages"),
                        new Allowed(
                                "vault-service/src/main/java/docvault/service/log/LibraryLog.java",
                                "import org.jboss.logmanager.",
                                "It removes each other handler"),
                        new Allowed(
                                "gateway/src/main/java/docvault/gateway/GatewayLog.java",
                                "System.out",
                                "The one place in the gateway that writes a line")));
    }

    private static List<Finding> check(Repository repository) {
        List<String> product =
                repository.pathsEndingWith(".java").stream()
                        .filter(path -> path.contains("/src/main/java/"))
                        .toList();
        return repository.find(LOG_OR_MESSAGE, product);
    }

    private static PlantedFault fault(String code) {
        return new PlantedFault("TEST-module/src/main/java/docvault/test/A.java", code + "\n");
    }
}
