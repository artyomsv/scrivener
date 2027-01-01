package docvault.arch;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Since 26.8.2, the admin API of Keycloak takes only a token with this scope (part 09, section
 * 11.1). Only the client that deletes users may have it.
 */
final class RealmAdminScope {

    private static final String SCOPE = "kc-admin-api";

    private RealmAdminScope() {}

    static List<String> problems(YamlNode realm) {
        List<String> problems = new ArrayList<>();
        for (YamlNode client : realm.at("clients").parts()) {
            String name = client.at("clientId").text();
            boolean has =
                    Stream.of("defaultClientScopes", "optionalClientScopes")
                            .anyMatch(key -> client.at(key).texts().contains(SCOPE));
            if (has != name.equals("docvault-accounts")) {
                problems.add(name + ": only docvault-accounts must have kc-admin-api");
            }
        }
        return problems;
    }
}
