package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-07: a feature uses only its own "dao", and a REST class uses none. Each DAO may take the
 * VaultRef, the proof of a loaded vault. Only OpenVault, SessionOwner and DeletionTask are a
 * KnownUser, so no other code can choose for whom it works.
 */
@Covers("NFR-10")
class DaoOfOneFeatureTest extends ArchitectureTest {

    private static final String SERVICE = "vault-service/src/main/java/docvault/service/";

    private static final Pattern FEATURE = Pattern.compile(".*/docvault/service/(\\w+)/.*");

    /** The feature, and the class when the code names one. */
    private static final Pattern DAO =
            Pattern.compile("\\bdocvault\\.service\\.(\\w+)(?:\\.\\w+)*?\\.dao\\b(?:\\.(\\w+))?");

    private static final Pattern REST =
            Pattern.compile(
                    "@(?:jakarta\\.ws\\.rs\\.)?(?:Path|GET|POST|PUT|PATCH|DELETE|HEAD|OPTIONS)\\b");

    /** Also a lambda or a method in the place of the object. */
    private static final Pattern KNOWN_USER =
            Pattern.compile(
                    "\\bKnownUser\\b|\\basKnownUser\\s*\\(\\s*"
                            + "(?:(?:\\([^()]*\\)|\\w+)\\s*->|[\\w.]+\\s*::)");

    private static final Set<String> MAY_NAME_KNOWN_USER =
            Set.of(
                    SERVICE + "db/KnownUser.java",
                    SERVICE + "db/Sql.java",
                    SERVICE + "session/OpenVault.java",
                    SERVICE + "session/SessionOwner.java",
                    SERVICE + "deletion/DeletionTask.java");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-07",
                DaoOfOneFeatureTest::check,
                List.of(
                        fault("import docvault.service.other.dao.OtherDao;"),
                        fault("import docvault.service.other.dao.*;"),
                        fault("import static docvault.service.other.dao.OtherDao.a;"),
                        fault("class A { docvault.service.other.dao.OtherDao a; }"),
                        new PlantedFault(
                                "TEST-module/src/main/java/docvault/test/A.java",
                                "import docvault.service.other.dao.OtherDao;\n"),
                        fault(
                                "import docvault.service.test.dao.TestDao;\n"
                                        + "@Path(\"/a\") class A {}"),
                        fault(
                                "import docvault.service.vault.dao.VaultRef;\n"
                                        + "class A { @GET void a(); }"),
                        new PlantedFault(
                                SERVICE + "test/dao/A.java",
                                "package docvault.service.test.dao;\n@Path(\"/a\") class A {}\n"),
                        fault("record A(String sub) implements KnownUser {}"),
                        fault("class A { Object a = new docvault.service.db.KnownUser() {}; }"),
                        fault("class A { void a() { sql.asKnownUser(() -> b, c); } }"),
                        fault("class A { void a() { sql.asKnownUser(\nb::sub, c); } }")),
                List.of());
    }

    private static PlantedFault fault(String code) {
        return new PlantedFault(SERVICE + "test/A.java", code + "\n");
    }

    @Test
    void theOwnDaoAndTheProofOfAVaultAreNoFault() {
        String service =
                """
                import docvault.service.test.dao.TestDao;
                class A { void a() { sql.asKnownUser(vault, b); } }
                """;
        String dao =
                """
                package docvault.service.test.dao;
                import docvault.service.vault.dao.VaultRef;
                """;
        String user = "record OpenVault(String sub) implements KnownUser {}\n";
        Repository repository =
                Repository.empty()
                        .with(SERVICE + "test/A.java", service)
                        .with(SERVICE + "test/dao/TestDao.java", dao)
                        .with(SERVICE + "test/B.java", "/** docvault.service.other.dao */\n@Path\n")
                        .with(SERVICE + "session/OpenVault.java", user);

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.pathsEndingWith(".java")) {
            if (path.contains("/src/main/java/")) {
                String code = Comments.removeWithTexts(repository.text(path));
                addDaos(findings, path, code);
                if (!MAY_NAME_KNOWN_USER.contains(path)) {
                    Matcher user = KNOWN_USER.matcher(code);
                    while (user.find()) {
                        findings.add(Finding.at(path, code, user.start(), user.group()));
                    }
                }
            }
        }
        return findings;
    }

    private static void addDaos(List<Finding> findings, String path, String code) {
        Matcher feature = FEATURE.matcher(path);
        String own = feature.matches() ? feature.group(1) : "";
        boolean rest = REST.matcher(code).find();
        Matcher dao = DAO.matcher(code);
        while (dao.find()) {
            boolean proof = dao.group(1).equals("vault") && "VaultRef".equals(dao.group(2));
            if (rest || (!proof && !dao.group(1).equals(own))) {
                findings.add(Finding.at(path, code, dao.start(), dao.group()));
            }
        }
    }
}
