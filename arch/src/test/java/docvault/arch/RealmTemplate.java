package docvault.arch;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * The realm template of Keycloak. It says what breaks part 09, section 11. A text never names a
 * value of the file, because a wrong value can be a secret.
 */
record RealmTemplate(YamlNode root) {

    static final String PATH = "deploy/keycloak/realm-docvault.json";

    private static final Set<String> KEYS_OF_USERS =
            Set.of("users", "federatedUsers", "groups", "credentials");

    private static final Set<String> KEYS_OF_MORE_RIGHTS =
            Set.of("composites", "defaultRoles", "defaultGroups");

    /** FreshLogins reads the level 1 as a login with the password (part 01, section 12.2). */
    private static final Set<String> KEYS_OF_LEVELS =
            Set.of("acr.loa.map", "webAuthnPolicyPasswordlessPasskeysEnabled");

    private static final Pattern KEY_OF_SECRET =
            Pattern.compile("(?i).*(?:secret|password|privateKey|accessToken|certificate)");

    /** A text of this length without a space is a key or a password, whatever its name is. */
    private static final Pattern LIKE_A_SECRET = Pattern.compile("[\\w+/=-]{32,}");

    private static final Pattern PLACEHOLDER = Pattern.compile("@[A-Z_]+@");

    /** The last two are here so that Keycloak does not give them to each user. */
    private static final Set<String> ROLES =
            Set.of(
                    "operator",
                    "corpus-editor",
                    "sandbox-runner",
                    "offline_access",
                    "uma_authorization");

    /** Keycloak makes this client itself and reads from the file only its permissions. */
    private static final String PERMISSIONS = "admin-permissions";

    /** All keys of this client. Another one could open a login to it, or give rights by default. */
    private static final Set<String> KEYS_OF_PERMISSIONS =
            Set.of("clientId", "authorizationServicesEnabled", "authorizationSettings", "policies");

    /** The only right in the realm, and the only client that has it (part 09, section 11.1). */
    private static final List<Map<String, String>> RIGHTS =
            List.of(
                    Map.of("type", "client", "clients", "[\"docvault-accounts\"]"),
                    Map.of(
                            "type", "scope",
                            "defaultResourceType", "Users",
                            "resources", "[\"Users\"]",
                            "scopes", "[\"manage\"]",
                            "applyPolicies", "[\"docvault-accounts\"]"));

    /** The client "account" is here so that Keycloak does not make its own with more rights. */
    private static final Set<String> CLIENTS =
            Set.of("docvault-web", "docvault-runner", "docvault-accounts", "account", PERMISSIONS);

    private static final String APP = "https://@PUBLIC_HOST_PORT@";

    static RealmTemplate read(String text) {
        return new RealmTemplate(YamlNode.read(text));
    }

    /** The settings are those of part 09, section 11.2, with their values in Keycloak. */
    List<String> problems(Map<String, String> settings) {
        List<String> problems = new ArrayList<>();
        checkEntries(root, problems);
        settings.forEach((name, value) -> {
            if (!root.at(name).text().equals(value)) {
                problems.add(name + " must be " + value);
            }
        });
        checkSecondFactor(problems);
        checkRoles(problems);
        checkClients(problems);
        checkPermissions(problems);
        return problems;
    }

    private static void checkEntries(YamlNode part, List<String> problems) {
        part.parts().forEach(item -> checkEntries(item, problems));
        part.entries()
                .forEach((key, value) -> {
                    checkEntry(key, value, problems);
                    checkEntries(value, problems);
                });
    }

    private static void checkEntry(String key, YamlNode value, List<String> problems) {
        if (KEYS_OF_USERS.contains(key)) {
            problems.add("a user: " + key);
        }
        if (KEYS_OF_MORE_RIGHTS.contains(key)) {
            problems.add("a role that gives more roles: " + key);
        }
        if (KEYS_OF_LEVELS.contains(key)) {
            problems.add("another meaning of the level of a login: " + key);
        }
        if (key.equals("authenticationFlowBindingOverrides")) {
            problems.add("a client with an own login flow: " + key);
        }
        for (String text : value.texts()) {
            boolean named = value.value() instanceof String && KEY_OF_SECRET.matcher(key).matches();
            if ((named && !PLACEHOLDER.matcher(text).matches())
                    || LIKE_A_SECRET.matcher(text).find()) {
                problems.add("a secret: " + key);
            }
            if (text.toLowerCase(Locale.ROOT).contains("http://")) {
                problems.add("an address without TLS: " + key);
            }
            if (text.contains("*")) {
                problems.add("a wildcard: " + key);
            }
        }
    }

    private void checkSecondFactor(List<String> problems) {
        YamlNode setUp = named(root.at("requiredActions"), "alias", "CONFIGURE_TOTP");
        if (!setUp.has("enabled", "true") || !setUp.has("defaultAction", "true")) {
            problems.add("a new user need not set up the second factor");
        }
        List<String> forms =
                List.of("auth-username-password-form REQUIRED", "auth-otp-form REQUIRED");
        if (!steps(root.at("browserFlow").text())
                        .equals(
                                List.of(
                                        "auth-cookie ALTERNATIVE",
                                        "docvault-login-forms ALTERNATIVE"))
                || !steps("docvault-login-forms").equals(forms)) {
            problems.add("the login flow does not always want both factors");
        }
        if (!steps(root.at("directGrantFlow").text())
                .equals(List.of("deny-access-authenticator REQUIRED"))) {
            problems.add("the realm permits the password grant");
        }
    }

    /** The steps of a login flow, for example "auth-otp-form REQUIRED". */
    private List<String> steps(String flow) {
        return named(root.at("authenticationFlows"), "alias", flow)
                .at("authenticationExecutions")
                .parts()
                .stream()
                .map(step ->
                        step.at("authenticator").text()
                                + step.at("flowAlias").text()
                                + " "
                                + step.at("requirement").text())
                .toList();
    }

    private void checkRoles(List<String> problems) {
        boolean own = names(root.at("roles").at("realm"), "name").equals(ROLES);
        if (!own || root.at("roles").at("client").exists()) {
            problems.add("the realm has other roles");
        }
        if (!root.at("defaultRole").has("name", "default-roles-docvault")) {
            problems.add("the default role of each user is another one");
        }
    }

    private void checkClients(List<String> problems) {
        YamlNode clients = root.at("clients");
        if (!names(clients, "clientId").equals(CLIENTS)) {
            problems.add("the realm has other clients");
        }
        for (YamlNode client : clients.parts()) {
            String name = client.at("clientId").text();
            if (name.equals(PERMISSIONS)) {
                continue;
            }
            for (String problem : problemsOf(client, name)) {
                problems.add(name + ": " + problem);
            }
        }
    }

    private void checkPermissions(List<String> problems) {
        YamlNode client = named(root.at("clients"), "clientId", PERMISSIONS);
        YamlNode settings = client.at("authorizationSettings");
        List<Map<String, String>> rights =
                settings.at("policies").parts().stream().map(RealmTemplate::settingsOf).toList();
        Set<String> keys = new TreeSet<>(client.entries().keySet());
        keys.addAll(settings.entries().keySet());
        if (!root.has("adminPermissionsEnabled", "true")
                || !keys.equals(KEYS_OF_PERMISSIONS)
                || !rights.equals(RIGHTS)) {
            problems.add("docvault-accounts must have the right to manage users, and nobody more");
        }
    }

    /** All settings of a policy that change its result. Its name must fit to "applyPolicies". */
    private static Map<String, String> settingsOf(YamlNode policy) {
        Map<String, String> settings = new TreeMap<>();
        policy.entries().forEach((key, value) -> settings.put(key, value.text()));
        policy.at("config").entries().forEach((key, value) -> settings.put(key, value.text()));
        settings.keySet().removeAll(Set.of("name", "description", "config"));
        return settings;
    }

    private static List<String> problemsOf(YamlNode client, String name) {
        List<String> problems = new ArrayList<>();
        for (String flow : List.of("directAccessGrantsEnabled", "implicitFlowEnabled")) {
            if (!client.has(flow, "false")) {
                problems.add(flow + " must be false");
            }
        }
        if (!client.has("fullScopeAllowed", "false")) {
            problems.add("its tokens hold each role of a user");
        }
        boolean login = client.has("standardFlowEnabled", "true");
        if (login != name.equals("docvault-web")) {
            problems.add("only docvault-web is for the login of people");
        }
        if (login && !client.at("attributes").has("pkce.code.challenge.method", "S256")) {
            problems.add("PKCE with S256 is not required");
        }
        if (!name.equals("account") && !client.has("publicClient", "false")) {
            problems.add("it needs no secret");
        }
        // FreshLogins needs "acr", and with "offline_access" a renewed token would keep the nonce.
        // Without a list, Keycloak takes the one of the realm.
        if (login
                && !(client.has("defaultClientScopes", "[acr, basic, profile, roles]")
                        && client.has("optionalClientScopes", "[]"))) {
            problems.add("other scopes than acr, basic, profile and roles");
        }
        if (!addresses(client).equals(login ? addressesOfTheApp() : Map.of())) {
            problems.add("other addresses than those of the app");
        }
        if (name.equals("docvault-runner") && !hasAudience(client)) {
            problems.add("the audience docvault-internal is missing");
        }
        if (!rolesInTheToken(client).equals(rolesOf(name))) {
            problems.add("other roles in its token");
        }
        return problems;
    }

    private static Map<String, String> addressesOfTheApp() {
        return Map.of(
                "redirectUris", "[" + APP + "/api/auth/callback]",
                "post.logout.redirect.uris", APP + "/",
                "backchannel.logout.url", APP + "/api/auth/backchannel-logout",
                "backchannel.logout.session.required", "true");
    }

    /** Each value that has an address, and each setting of the logout. */
    private static Map<String, String> addresses(YamlNode client) {
        Map<String, String> addresses = new TreeMap<>();
        for (String key : List.of("redirectUris", "webOrigins", "rootUrl", "baseUrl", "adminUrl")) {
            if (!client.at(key).items().isEmpty()) {
                addresses.put(key, client.at(key).text());
            }
        }
        client.at("attributes")
                .entries()
                .forEach((key, value) -> {
                    if (key.contains("logout") || key.contains("uri")) {
                        addresses.put(key, value.text());
                    }
                });
        return addresses;
    }

    private static boolean hasAudience(YamlNode client) {
        return mappers(client, "oidc-audience-mapper").stream()
                .anyMatch(config ->
                        config.has("included.custom.audience", "docvault-internal")
                                && config.has("access.token.claim", "true"));
    }

    private static List<String> rolesInTheToken(YamlNode client) {
        return mappers(client, "oidc-hardcoded-role-mapper").stream()
                .map(config -> config.at("role").text())
                .toList();
    }

    private static List<String> rolesOf(String client) {
        return client.equals("docvault-runner") ? List.of("sandbox-runner") : List.of();
    }

    private static List<YamlNode> mappers(YamlNode client, String type) {
        return client.at("protocolMappers").parts().stream()
                .filter(mapper -> mapper.has("protocolMapper", type))
                .map(mapper -> mapper.at("config"))
                .toList();
    }

    private static YamlNode named(YamlNode list, String key, String name) {
        return list.parts().stream()
                .filter(item -> item.has(key, name))
                .findFirst()
                .orElse(new YamlNode(null));
    }

    private static Set<String> names(YamlNode list, String key) {
        Set<String> names = new TreeSet<>();
        list.parts().forEach(item -> names.add(item.at(key).text()));
        return names;
    }
}
