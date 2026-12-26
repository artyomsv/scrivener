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
 * also has an entry in the isolation list, so T-ISO-01 attacks it. A path with a fresh check must
 * wait until a filter reads the annotation FreshCheck, or it would answer without the check.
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
                        new PlantedFault(FILE, exports("meGet")),
                        new PlantedFault(
                                FILE, "@Path(A.B) class A { @GET @Needs(State.L) void a() {} }\n")),
                List.of());
    }

    private static PlantedFault fault(String method) {
        return new PlantedFault(FILE, "@Path(\"/api/jobs\")\nclass A { " + method + " }\n");
    }

    private static String exports(String operationId) {
        return "@Path(\"/api/exports\") class A { @POST @Needs(State.V) @FreshCheck(EXPORT)"
                + " @Operation(operationId = \"%s\") void a() {} }\n".formatted(operationId);
    }

    @Test
    void aPathWithAFreshCheckIsAFault() {
        Repository repository =
                Repository.empty()
                        .with(NameLists.README, Repository.ofThisBuild().text(NameLists.README))
                        .with(ISOLATION, "a:\n")
                        .with(FILE, exports("a"));

        assertEquals(
                List.of("POST /api/exports needs a fresh check, and no filter reads it yet"),
                check(repository).stream().map(Finding::text).toList());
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
        Map<String, String> permitted = states(repository);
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
            } else if (permitted.get(name).equals(FRESH)) {
                text = name + " needs a fresh check, and no filter reads it yet";
            } else if (!permitted.get(name).equals(method.state())) {
                text = name + " needs " + permitted.get(name) + " in README, section 8";
            } else if (!attacked.contains(method.id())) {
                text = name + " has no operation ID with an entry in isolation.yaml";
            }
            if (!text.isEmpty()) {
                findings.add(new Finding(method.file(), method.line(), text));
            }
        }
        return findings;
    }

    private static Map<String, String> states(Repository repository) {
        Map<String, String> states = new HashMap<>();
        for (Row row : SpecSection.of(repository, NameLists.README, "## 8. ").rows()) {
            Matcher path = METHOD_AND_PATH.matcher(row.cells().getFirst());
            if (path.matches()) {
                Matcher state = STATE.matcher(row.cells().get(2));
                if (!state.matches()) {
                    throw new IllegalStateException("README has no state for " + path.group(2));
                }
                String needed = state.group().equals(FRESH) ? FRESH : state.group(1);
                states.put(path.group(1) + " " + path.group(2), needed);
            }
        }
        if (states.isEmpty()) {
            throw new IllegalStateException("README, section 8 has no paths");
        }
        return states;
    }
}
