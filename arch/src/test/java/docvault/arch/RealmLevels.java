package docvault.arch;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * What a realm template could do to the level of a login. FreshLogins reads the level 1 as a login
 * with the password (part 01, section 12.2). The names and their effect come from the sources of
 * Keycloak 26.8.4, and nobody has tried each of them with a server.
 */
final class RealmLevels {

    /**
     * Other names for the levels, a passkey in place of the password (Keycloak knows this setting
     * by two names), a login at another service, and a change of a client by a policy.
     */
    private static final Set<String> KEYS =
            Set.of(
                    "acr.loa.map",
                    "webAuthnPolicyPasswordlessPasskeysEnabled",
                    "webAuthnPolicyPasskeysEnabledPasswordless",
                    "identityProviders",
                    "clientProfiles",
                    "clientPolicies");

    /** All of the only own scope, so it has no mapper. */
    private static final Set<String> KEYS_OF_THE_SCOPE = Set.of("name", "description", "protocol");

    private RealmLevels() {}

    static List<String> problems(YamlNode realm) {
        List<String> problems = new ArrayList<>();
        checkKeys(realm, problems);
        // A mapper of a client or of a scope could write a level that Keycloak did not give.
        for (YamlNode client : realm.at("clients").parts()) {
            if (client.has("clientId", "docvault-web") && client.at("protocolMappers").exists()) {
                problems.add("docvault-web: it changes its tokens");
            }
        }
        List<YamlNode> scopes = realm.at("clientScopes").parts();
        if (scopes.size() != 1
                || !scopes.getFirst().has("name", "offline_access")
                || !scopes.getFirst().entries().keySet().equals(KEYS_OF_THE_SCOPE)) {
            problems.add("the realm has other scopes of its own");
        }
        return problems;
    }

    /** At each place, because a client can have some of them too. */
    private static void checkKeys(YamlNode part, List<String> problems) {
        part.parts().forEach(item -> checkKeys(item, problems));
        part.entries()
                .forEach((key, value) -> {
                    if (KEYS.contains(key)) {
                        problems.add("another meaning of the level of a login: " + key);
                    }
                    checkKeys(value, problems);
                });
    }
}
