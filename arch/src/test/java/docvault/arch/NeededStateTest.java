package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.SpecSection.Row;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-08: each REST method names its least state with Needs, and it is the one of README, section
 * 8. So nobody can forget the check of a new path, and nobody can weaken one in the code alone. It
 * also has an entry in the isolation list, so T-ISO-01 attacks it. It has the annotation FreshCheck
 * exactly when README names a fresh check, with the purposes of part 01, section 14. Else the check
 * of another action would be enough. This rule does not see if the action really uses the check.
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

    /** Also in "L, or V+F to delete at once": then only some of the requests need the check. */
    private static final String FRESH = "V+F";

    private static final String KEYS = "docs/spec/01-keys-and-sessions.md";

    /**
     * What the specification says about a path.
     *
     * @param freshChecks the purposes of its fresh check, or empty
     */
    private record Needed(String state, Set<String> freshChecks) {}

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
                                "@GET @FreshCheck(EXPORT) @Needs(State.L)"
                                        + " @Operation(operationId = \"meGet\") void a() {}"),
                        new PlantedFault(FILE, exports("@FreshCheck(GIVE_CONSENT)", "meGet")),
                        new PlantedFault(
                                FILE,
                                exports("@FreshCheck(CheckPurpose.EXPORT)", "meGet")
                                        .replace("exports", "vault/key-change")),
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
        String export = exports("@FreshCheck(CheckPurpose.EXPORT)", "a");

        assertEquals(List.of(), textsOf(export));
        assertEquals(
                List.of("POST /api/exports has the fresh checks [], but it needs [EXPORT]"),
                textsOf(exports("", "a")));
        assertEquals(
                List.of("POST /api/uploads has the fresh checks [EXPORT], but it needs []"),
                textsOf(export.replace("exports", "uploads")));
        assertEquals(
                List.of(
                        "POST /api/vault/key-change has the fresh checks [EXPORT], but it needs"
                                + " [LOST_METHOD]"),
                textsOf(export.replace("exports", "vault/key-change")));
    }

    /** It works without the check too, but then the deletion waits. */
    @Test
    void theDeletionOfTheAccountCanHaveAFreshCheck() {
        String deletion =
                exports("@FreshCheck(CheckPurpose.DELETE_ACCOUNT)", "a")
                        .replace("exports", "account/deletion")
                        .replace("State.V", "State.L");

        assertEquals(List.of(), textsOf(deletion));
    }

    /** Else a line that got lost in README takes the fresh check away, and nobody sees it. */
    @Test
    void theTwoDocumentsMustNameTheSameActions() {
        String readme = Repository.ofThisBuild().text(NameLists.README);
        for (Map.Entry<String, String> planted :
                Map.of(
                                "| V+F |", "| V |",
                                "| POST `/api/exports` |", "| `/api/exports` |")
                        .entrySet()) {
            String changed = readme.replace(planted.getKey(), planted.getValue());
            assertNotEquals(readme, changed);

            IllegalStateException fault =
                    assertThrows(
                            IllegalStateException.class,
                            () -> check(specification(changed).with(ISOLATION, "a:\n")));

            assertTrue(fault.getMessage().contains("has no V+F in README"), fault::getMessage);
        }
    }

    private static List<String> textsOf(String source) {
        Repository repository = specification().with(ISOLATION, "a:\n").with(FILE, source);
        return check(repository).stream().map(Finding::text).toList();
    }

    /** The two documents of today, and no code. */
    private static Repository specification() {
        return specification(Repository.ofThisBuild().text(NameLists.README));
    }

    private static Repository specification(String readme) {
        return Repository.empty()
                .with(NameLists.README, readme)
                .with(KEYS, Repository.ofThisBuild().text(KEYS));
    }

    @Test
    void aMethodAsInTheReadmeIsNoFault() {
        Repository repository =
                specification()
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
            } else if (!permitted.get(name).freshChecks().equals(method.freshChecks())) {
                text =
                        "%s has the fresh checks %s, but it needs %s"
                                .formatted(
                                        name,
                                        method.freshChecks(),
                                        permitted.get(name).freshChecks());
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
        Map<String, Set<String>> purposes = purposes(repository);
        Map<String, Needed> states = new HashMap<>();
        for (Row row : SpecSection.of(repository, NameLists.README, "## 8. ").rows()) {
            Matcher path = METHOD_AND_PATH.matcher(row.cells().getFirst());
            if (path.matches()) {
                String cell = row.cells().get(2);
                Matcher state = STATE.matcher(cell);
                if (!state.matches()) {
                    throw new IllegalStateException("README has no state for " + path.group(2));
                }
                String name = path.group(1) + " " + path.group(2);
                Set<String> freshChecks =
                        cell.contains(FRESH) ? purposes.getOrDefault(name, Set.of()) : Set.of();
                if (cell.contains(FRESH) && freshChecks.isEmpty()) {
                    throw new IllegalStateException(KEYS + " has no purpose for " + name);
                }
                states.put(name, new Needed(state.group(1), freshChecks));
            }
        }
        if (states.isEmpty()) {
            throw new IllegalStateException("README, section 8 has no paths");
        }
        for (String name : purposes.keySet()) {
            if (!states.containsKey(name) || states.get(name).freshChecks().isEmpty()) {
                throw new IllegalStateException(name + " has no V+F in README, section 8");
            }
        }
        return states;
    }

    /** The purposes of each action, from the table of part 01, section 14. */
    private static Map<String, Set<String>> purposes(Repository repository) {
        Map<String, Set<String>> purposes = new HashMap<>();
        for (Row row : SpecSection.of(repository, KEYS, "## 14. ").rows()) {
            Matcher path = METHOD_AND_PATH.matcher(row.cells().get(1));
            if (path.matches()) {
                purposes.computeIfAbsent(
                                path.group(1) + " " + path.group(2), name -> new TreeSet<>())
                        .addAll(SpecSection.codes(row.cells().getFirst()));
            }
        }
        return purposes;
    }
}
