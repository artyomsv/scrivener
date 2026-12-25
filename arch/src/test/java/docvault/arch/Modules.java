package docvault.arch;

import static java.util.Map.entry;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** The Java modules and what each may depend on (specification README, section 3.1). */
final class Modules {

    static final String VAULT_CRYPTO = "vault-crypto";
    static final String VAULT_SERVICE = "vault-service";
    static final String PACK = "pack-ch-zh-tax";
    static final String TINK = "com.google.crypto.tink:";

    /** Modules, and the start of "group:name" for each library that its product code may use. */
    record Permitted(Set<String> modules, List<String> libraries) {}

    private static final List<String> NONE = List.of();

    /** A Quarkus service takes the parts of Quarkus that it needs. T-ARC-04 looks at Tink. */
    private static final List<String> ALL = List.of("");

    /** Each Java module of the table. It does not matter if the module exists already. */
    static final Map<String, Permitted> TABLE =
            Map.ofEntries(
                    module(VAULT_CRYPTO, Set.of(), List.of(TINK)),
                    module("job-contract", Set.of(), NONE),
                    module("pack-api", Set.of(), NONE),
                    module(PACK, Set.of("pack-api"), NONE),
                    module("text-index", Set.of(), List.of("org.apache.lucene:")),
                    module(
                            VAULT_SERVICE,
                            Set.of(VAULT_CRYPTO, "job-contract", "pack-api", "text-index"),
                            ALL),
                    module("sandbox-api", Set.of("job-contract"), NONE),
                    module(
                            "sandbox-docker",
                            Set.of("sandbox-api"),
                            List.of("com.github.docker-java:")),
                    module("sandbox-k8s", Set.of("sandbox-api"), List.of("io.fabric8:")),
                    module(
                            "sandbox-runner",
                            Set.of("sandbox-api", "sandbox-docker", "sandbox-k8s", "job-contract"),
                            ALL),
                    module("sandbox-probe", Set.of(), NONE),
                    module(
                            "gateway",
                            Set.of("job-contract", "fake-ai"),
                            List.of(
                                    "com.fasterxml.jackson.core:jackson-core",
                                    "tools.jackson.core:jackson-core")),
                    module(
                            "agent",
                            Set.of(VAULT_CRYPTO, "job-contract", "text-index"),
                            List.of("dev.langchain4j:")),
                    module("arch", Set.of(), NONE),
                    module("fake-ai", Set.of(), NONE),
                    module("stack-tests", Set.of(VAULT_CRYPTO, "fake-ai"), NONE));

    private Modules() {}

    private static Map.Entry<String, Permitted> module(
            String name, Set<String> modules, List<String> libraries) {
        return entry(name, new Permitted(modules, libraries));
    }

    static String buildFile(String module) {
        return module + "/build.gradle.kts";
    }
}
