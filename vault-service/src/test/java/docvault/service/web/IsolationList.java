package docvault.service.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import docvault.service.vault.CheckPurpose;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** The file isolation.yaml, and what is wrong in it before a request is sent. */
final class IsolationList {

    /** How a route is attacked (docs/spec/10, section 6.2). */
    enum AttackClass {
        ID,
        BODY_ID,
        LIST,
        SELF,
        ROLE,
        PUBLIC
    }

    /**
     * The entry of one operation.
     *
     * @param path the values of the variables of the path
     * @param query the text after the "?", or empty for none. It never has an ID
     * @param body a valid body, or empty for none
     * @param raw the same for a path that takes bytes and no JSON
     * @param check only for SELF: the purpose of the check that each own request needs, or null
     * @param mayChange the fields of the answer that are new each time, each with its reason
     */
    record Entry(
            @JsonProperty("class") AttackClass attackClass,
            @JsonProperty("path") Map<String, String> path,
            @JsonProperty("query") String query,
            @JsonProperty("body") Map<String, Object> body,
            @JsonProperty("raw") String raw,
            @JsonProperty("check") CheckPurpose check,
            @JsonProperty("mayChange") Map<String, String> mayChange) {

        Entry {
            if (attackClass == null) {
                throw new IllegalArgumentException("an entry has no class");
            }
            path = path == null ? Map.of() : Map.copyOf(path);
            query = query == null ? "" : query;
            if (holdsAPlace(query)) {
                throw new IllegalArgumentException("a query has an ID");
            }
            // A field of a PATCH can be null, so this is no Map.copyOf.
            body = body == null ? null : Collections.unmodifiableMap(body);
            if (raw != null && body != null) {
                throw new IllegalArgumentException("an entry has two bodies");
            }
            mayChange = mayChange == null ? Map.of() : Map.copyOf(mayChange);
            if (mayChange.values().stream().anyMatch(String::isBlank)) {
                throw new IllegalArgumentException("a field that may change has no reason");
            }
        }

        Entry(AttackClass attackClass, Map<String, String> path, Map<String, Object> body) {
            this(attackClass, path, null, body, null, null, null);
        }

        /** Empty for none, and also for the body "{}". */
        @Override
        public Map<String, Object> body() {
            return body == null ? Map.of() : body;
        }

        String contentType() {
            return raw == null ? "application/json" : "application/octet-stream";
        }

        String bodyText() {
            if (raw != null) {
                return raw;
            }
            return body == null ? "" : new JsonObject(body).encode();
        }
    }

    /** "{document}" stands for the ID of a document. In JSON, a quote follows each open bracket. */
    static final Pattern PLACE = Pattern.compile("\\{([a-z][A-Za-z]*)}");

    /** Its list holds nothing that the frame made, so ChangesCallTest attacks it. */
    private static final String EMPTY_WITHOUT_A_CURSOR = "changesGet";

    private IsolationList() {}

    static Map<String, Entry> ofTheProduct() throws IOException {
        try (InputStream file =
                Thread.currentThread()
                        .getContextClassLoader()
                        .getResourceAsStream("isolation.yaml")) {
            return parse(new String(file.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    /** Refuses an unknown field, an unknown class, an empty entry and a second one. */
    static Map<String, Entry> parse(String text) {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        Object loaded = new Yaml(new SafeConstructor(options)).load(text);
        Map<String, Entry> entries =
                new ObjectMapper()
                        .convertValue(loaded, new TypeReference<TreeMap<String, Entry>>() {});
        if (entries.containsValue(null)) {
            throw new IllegalArgumentException("an entry is empty");
        }
        return entries;
    }

    /** Each operation has one entry, and each entry has an operation of its class. */
    static List<String> problems(Collection<ApiOperation> operations, Map<String, Entry> entries) {
        List<String> problems = new ArrayList<>();
        TreeSet<String> unused = new TreeSet<>(entries.keySet());
        for (ApiOperation operation : operations) {
            unused.remove(operation.id());
            Entry entry = entries.get(operation.id());
            if (entry == null) {
                problems.add(operation.id() + " has no entry in isolation.yaml");
            } else {
                problems.addAll(problems(operation, entry));
            }
        }
        unused.forEach(id -> problems.add(id + " is in isolation.yaml, but no route has this ID"));
        return problems;
    }

    /** What the OpenAPI file already says against this entry. */
    static List<String> problems(ApiOperation operation, Entry entry) {
        List<String> problems = new ArrayList<>();
        AttackClass given = entry.attackClass();
        if (operation.needs().role().isPresent() != (given == AttackClass.ROLE)) {
            problems.add("only a route with the state CE or OP is ROLE, and each of them is");
        }
        if (!operation.variables().containsAll(entry.path().keySet())) {
            problems.add("the path does not have each of " + entry.path().keySet());
        }
        if (given != AttackClass.ROLE) {
            operation
                    .openIds(entry.body())
                    .forEach(name -> problems.add("the body has no ID in its field " + name));
            if (given != AttackClass.BODY_ID && holdsAPlace(entry.bodyText())) {
                problems.add("the body has an ID, so it is BODY_ID");
            }
        }
        operation
                .idsInTheQuery()
                .forEach(name -> problems.add("the query has the ID " + name + ", and none may"));
        if (operation.givesAList()
                && given == AttackClass.SELF
                && !operation.id().equals(EMPTY_WITHOUT_A_CURSOR)) {
            problems.add("the answer is a list, so it is LIST");
        }
        if (entry.check() != null
                && (given != AttackClass.SELF || !operation.canUse(entry.check()))) {
            problems.add("only a SELF with a fresh check of this purpose has a check");
        }
        if (given != AttackClass.SELF && !entry.mayChange().isEmpty()) {
            problems.add("only the answer of SELF is compared, so no other class has mayChange");
        }
        problems.addAll(wrongPlaces(operation, entry));
        return problems.stream().map(text -> operation.id() + ": " + text).toList();
    }

    private static List<String> wrongPlaces(ApiOperation operation, Entry entry) {
        List<String> problems = new ArrayList<>();
        switch (entry.attackClass()) {
            case ID -> {
                if (entry.path().values().stream().noneMatch(IsolationList::holdsAPlace)) {
                    problems.add("ID needs a value like \"{document}\" in its path");
                }
                problems.addAll(openVariables(operation, entry));
            }
            case BODY_ID -> {
                if (!holdsAPlace(entry.bodyText())) {
                    problems.add("BODY_ID needs a value like \"{document}\" in its body");
                }
                problems.addAll(openVariables(operation, entry));
            }
            case LIST, SELF -> {
                if (!operation.variables().isEmpty()) {
                    problems.add("the path has a variable, so it is not " + entry.attackClass());
                }
            }
            case PUBLIC -> problems.addAll(openVariables(operation, entry));
            case ROLE -> {}
        }
        return problems;
    }

    /** Without its value, the frame would send a random ID and learn nothing. */
    private static List<String> openVariables(ApiOperation operation, Entry entry) {
        return operation.variables().stream()
                .filter(name -> {
                    String value = entry.path().getOrDefault(name, "");
                    return ApiOperation.isNameOfAnId(name) ? !holdsAPlace(value) : value.isEmpty();
                })
                .map(name -> "the variable " + name + " has no value of its kind")
                .toList();
    }

    static boolean holdsAPlace(String text) {
        return PLACE.matcher(text).find();
    }

    /** The IDs in the order of the places. A place without an ID in the list gets a random one. */
    static String withIds(String text, List<String> ids) {
        Iterator<String> next = ids.iterator();
        return PLACE.matcher(text)
                .replaceAll(place -> next.hasNext() ? next.next() : UUID.randomUUID().toString());
    }
}
