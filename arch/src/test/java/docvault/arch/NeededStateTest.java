package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.SpecSection.Row;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-08: each REST method names its least state with Needs, and it is the one of README, section
 * 8. So nobody can forget the check of a new path, and nobody can weaken one in the code alone. It
 * also has an entry in the isolation list, so T-ISO-01 attacks it. It has the annotation FreshCheck
 * exactly when README names a fresh check, because then the service refuses to go on without one.
 */
@Covers("NFR-14")
class NeededStateTest extends ArchitectureTest {

    private static final String FILE = "TEST-module/src/main/java/docvault/test/A.java";

    private static final String ISOLATION = "vault-service/src/test/resources/isolation.yaml";

    private static final Pattern ENTRY = Pattern.compile("(?m)^(\\w+):");

    /** For example: GET `/api/changes?after={cursor}`. */
    private static final Pattern METHOD_AND_PATH = Pattern.compile("([A-Z]+) `(/api/[^`?]*).*");

    /** "V+F" is V with a fresh check, and that one has its own annotation. */
    private static final Pattern STATE = Pattern.compile("(CE|OP|[ALSV])\\b.*");

    private static final String FRESH = "V+F";

    /** What README, section 8 says about a path. */
    private record Needed(String state, boolean hasFreshCheck) {}

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-08",
                NeededStateTest::check,
                List.of(
                        fault("@GET public void a() {}"),
                        fault("@GET @Path(\"/{jobId}\") public void a(@PathParam(\"a\") int b) {}"),
                        fault("@Path(\"/{jobId}\") @Needs(State.L) public Object a() {}"),
                        fault("@GET @Needs(State.A) public void a() {}"),
                        fault("@PUT @Needs(State.L) public void a() {}"),
                        fault("@GET @Needs(State.L) @Path(A.PATH) public void a() {}"),
                        fault("/* @Needs(State.L) */ @jakarta.ws.rs.GET public void a() {}"),
                        fault("@GET @Needs(State.L) public void a() {}"),
                        fault(
                                "@GET @Needs(State.L) @Operation(operationId = \"testGet\")"
                                        + " public void a() {}"),
                        new PlantedFault(FILE, exports("", "meGet")),
                        fault(
                                "@GET @Needs(State.L) @FreshCheck(EXPORT) @Operation(operationId ="
                                    + " \"meGet\") public void a() {}"),
                        new PlantedFault(
                                FILE, "@Path(A.B) class A { @GET @Needs(State.L) void a() {} }\n")),
                List.of());
    }

    private static PlantedFault fault(String method) {
        return new PlantedFault(FILE, "@Path(\"/api/jobs\")\nclass A { " + method + " }\n");
    }

    private static String exports(String freshCheck, String operationId) {
        return "@Path(\"/api/exports\") class A { @POST @Needs(State.V) %s".formatted(freshCheck)
                + " @Operation(operationId = \"%s\") void a() {} }\n".formatted(operationId);
    }

    @Test
    void aFreshCheckIsInTheCodeAndInTheReadme() {
        assertEquals(
                List.of("POST /api/exports has no @FreshCheck, and README, section 8 needs it"),
                textsOf(exports("", "a")));
        assertEquals(List.of(), textsOf(exports("@FreshCheck(EXPORT)", "a")));
        assertEquals(
                List.of("POST /api/uploads has @FreshCheck, and README, section 8 does not"),
                textsOf(exports("@FreshCheck(EXPORT)", "a").replace("exports", "uploads")));
    }

    /** With the README of today. */
    private static List<String> textsOf(String source) {
        Repository repository =
                Repository.empty()
                        .with(NameLists.README, Repository.ofThisBuild().text(NameLists.README))
                        .with(ISOLATION, "a:\n")
                        .with(FILE, source);
        return check(repository).stream().map(Finding::text).toList();
    }

    @Test
    void aMethodAsInTheReadmeIsNoFault() {
        Repository repository =
                Repository.empty()
                        .with(NameLists.README, Repository.ofThisBuild().text(NameLists.README))
                        .with(ISOLATION, "a:\n  class: SELF\nb:\nc:\ne:\nf: { class: LIST }\n")
                        .with(
                                FILE,
                                """
                                @Path("/api/jobs")
                                class A {
                                    @GET @Needs(State.L) @Operation(operationId = "a")
                                    public void a() {}
                                    @GET @Needs(State.L) @Path("/{jobId}")
                                    @Operation(summary = "TEST", operationId = "b")
                                    public void b(@PathParam("jobId") String id) {}
                                    @POST @Path("/{jobId}/retry") @Needs(State.V)
                                    @Operation(operationId = "c") void c() {}
                                    public void d() {}
                                }
                                @Path("/api/uploads")
                                class B {
                                    @POST @Needs(State.V) @Operation(operationId = "e")
                                    void a() {}
                                }
                                @Path("/api/changes")
                                class C {
                                    @GET @Needs(State.L) @Operation(operationId = "f")
                                    void a() {}
                                }
                                """);

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        Map<String, Needed> permitted = states(repository);
        Set<String> attacked =
                ENTRY.matcher(repository.text(ISOLATION))
                        .results()
                        .map(entry -> entry.group(1))
                        .collect(Collectors.toSet());
        List<Finding> findings = new ArrayList<>();
        for (RestMethods method : RestMethods.of(repository)) {
            String name = method.method() + " " + method.path();
            String text = "";
            if (method.method().isEmpty()) {
                text = "a path without a method like GET";
            } else if (method.path().isEmpty()) {
                text = method.method() + " has a path that is no plain text";
            } else if (method.state().isEmpty()) {
                text = name + " has no state in @Needs";
            } else if (!permitted.containsKey(name)) {
                text = name + " is not in README, section 8";
            } else if (!permitted.get(name).state().equals(method.state())) {
                text = name + " needs " + permitted.get(name).state() + " in README, section 8";
            } else if (permitted.get(name).hasFreshCheck() && !method.hasFreshCheck()) {
                text = name + " has no @FreshCheck, and README, section 8 needs it";
            } else if (!permitted.get(name).hasFreshCheck() && method.hasFreshCheck()) {
                text = name + " has @FreshCheck, and README, section 8 does not";
            } else if (!attacked.contains(method.id())) {
                text = name + " has no operation ID with an entry in isolation.yaml";
            }
            if (!text.isEmpty()) {
                findings.add(new Finding(method.file(), method.line(), text));
            }
        }
        return findings;
    }

    private static Map<String, Needed> states(Repository repository) {
        Map<String, Needed> states = new HashMap<>();
        for (Row row : SpecSection.of(repository, NameLists.README, "## 8. ").rows()) {
            Matcher path = METHOD_AND_PATH.matcher(row.cells().getFirst());
            if (path.matches()) {
                String cell = row.cells().get(2);
                Matcher state = STATE.matcher(cell);
                if (!state.matches()) {
                    throw new IllegalStateException("README has no state for " + path.group(2));
                }
                states.put(
                        path.group(1) + " " + path.group(2),
                        new Needed(state.group(1), cell.contains(FRESH)));
            }
        }
        if (states.isEmpty()) {
            throw new IllegalStateException("README, section 8 has no paths");
        }
        return states;
    }
}
