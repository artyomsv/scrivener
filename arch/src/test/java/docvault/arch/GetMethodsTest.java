package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-09: each GET is in one list with its effect. Another site can start a GET with the login of
 * a person, so a new one needs a line that somebody reads in the review.
 */
@Covers("NFR-17")
class GetMethodsTest extends ArchitectureTest {

    private static final String LIST = "arch/src/test/resources/get-methods.txt";
    private static final String FILE = "TEST-module/src/main/java/docvault/test/A.java";
    private static final String LOGOUT = "/api/auth/logout";
    private static final String LOGIN = "/api/auth/login";

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-09",
                GetMethodsTest::check,
                List.of(
                        new PlantedFault(
                                FILE, "@Path(\"/api/TEST\") class A { @GET void a() {} }\n"),
                        new PlantedFault(FILE, "@Path(A.B) class A { @GET void a() {} }\n"),
                        added("/api/TEST no effect"),
                        added("/api/me no effect"),
                        added("/api/me"),
                        added("/api/TEST fresh login"),
                        new PlantedFault(
                                LIST, list().replaceAll("(?m)^(/api/me) .*", "$1 fresh login")),
                        new PlantedFault(
                                LIST, list().replaceAll("(?m)^(" + LOGIN + ") .*", "$1 no effect")),
                        new PlantedFault(LIST, list().replace(LOGOUT, "/api/TEST")),
                        new PlantedFault(LIST, list().replaceAll("no effect", "small effect")),
                        new PlantedFault(LIST, list().replaceAll("no effect", "logout"))),
                List.of());
    }

    private static String list() {
        return Repository.ofThisBuild().text(LIST);
    }

    private static PlantedFault added(String line) {
        return new PlantedFault(LIST, list() + line + "\n");
    }

    @Test
    void bothUsualEffectsArePermitted() {
        Repository repository =
                Repository.empty()
                        .with(
                                FILE,
                                """
                                @Path("/api/TEST")
                                class A {
                                    @GET void a() {}
                                    @GET @Path("/{testId}") void b() {}
                                    @POST @Path("/other") void c() {}
                                }
                                """)
                        .with(
                                LIST,
                                """
                                # TEST
                                /api/TEST            no effect

                                /api/TEST/{testId}   access log line
                                /api/auth/logout     logout
                                """);

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        Map<String, Integer> listed = listed(repository, findings);
        // No resource has the logout: Quarkus answers it.
        if (listed.remove(LOGOUT) == null) {
            findings.add(new Finding(LIST, 1, LOGOUT + " is missing"));
        }
        List<String> found = new ArrayList<>();
        for (RestMethods method : RestMethods.of(repository)) {
            if (method.method().equals("GET")) {
                found.add(method.path());
                if (!listed.containsKey(method.path())) {
                    String text = "GET " + method.path() + " is not in " + LIST;
                    findings.add(new Finding(method.file(), method.line(), text));
                }
            }
        }
        listed.forEach((path, line) -> {
            if (!found.contains(path)) {
                findings.add(new Finding(LIST, line, path + " has no GET in the code"));
            }
        });
        return findings;
    }

    /** The paths with their lines. A line in another form is a finding. */
    private static Map<String, Integer> listed(Repository repository, List<Finding> findings) {
        Map<String, Integer> listed = new TreeMap<>();
        String[] lines = repository.text(LIST).split("\n", -1);
        for (int index = 0; index < lines.length; index++) {
            if (lines[index].isEmpty() || lines[index].startsWith("#")) {
                continue;
            }
            String[] parts = lines[index].split(" +", 2);
            boolean known = parts.length == 2 && isPermitted(parts[0], parts[1]);
            if (!known || listed.put(parts[0], index + 1) != null) {
                findings.add(new Finding(LIST, index + 1, "wrong or second line: " + parts[0]));
            }
        }
        return listed;
    }

    private static boolean isPermitted(String path, String effect) {
        return switch (path) {
            case LOGOUT -> effect.equals("logout");
            case LOGIN -> effect.equals("fresh login");
            default -> effect.equals("no effect") || effect.equals("access log line");
        };
    }
}
