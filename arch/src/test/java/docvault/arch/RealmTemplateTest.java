package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-19: the realm template of Keycloak has no user and no secret, and it permits only the login
 * with a second factor (part 09, section 11). ci/test-keycloak-realm.sh loads it into a real
 * server.
 */
@Covers({"FR-12", "NFR-16"})
class RealmTemplateTest extends ArchitectureTest {

    private static final String PATH = RealmTemplate.PATH;

    private static final String PART_09 = "docs/spec/09-build-deploy-operate.md";

    private static final String CONFIGURATION = "vault-service/src/main/resources/application.yml";

    private static final String LOGIN_MAX = "docvault.session.login-max";

    private static final Pattern IDLE_AND_MAX = Pattern.compile("(\\d+) min / (\\d+) h\\b.*");

    private static final String TLS_ONLY = "\"sslRequired\": \"all\"";

    private static final String RIGHT =
            "docvault-accounts must have the right to manage users, and nobody more";

    private static final String SCOPES =
            "docvault-web: other scopes than acr, basic, profile and roles";

    private static final String OWN_SCOPES = "the realm has other scopes of its own";

    /** A change of the template, and the words that the rule must find for it. */
    private record Fault(String from, String to, String finding) {}

    /** A setting that changes the meaning of the level, behind another one. */
    private static Fault level(String place, String key, String value) {
        return new Fault(
                place,
                place + ", \"" + key + "\": " + value,
                "another meaning of the level of a login: " + key);
    }

    private static final List<Fault> FAULTS =
            List.of(
                    new Fault(TLS_ONLY, TLS_ONLY + ", \"users\": []", "a user: users"),
                    new Fault(
                            "\"pkce.code.challenge.method\"",
                            "\"acr.loa.map\": \"{}\", \"pkce.code.challenge.method\"",
                            "another meaning of the level of a login: acr.loa.map"),
                    new Fault(
                            "\"CreateDefaultClientScopes\"",
                            "\"acr.loa.map\": \"{}\", \"CreateDefaultClientScopes\"",
                            "another meaning of the level of a login: acr.loa.map"),
                    level(TLS_ONLY, "webAuthnPolicyPasswordlessPasskeysEnabled", "true"),
                    level(
                            "\"CreateDefaultClientScopes\": \"true\"",
                            "webAuthnPolicyPasskeysEnabledPasswordless",
                            "\"true\""),
                    level(TLS_ONLY, "identityProviders", "[{ \"alias\": \"TEST\" }]"),
                    level(TLS_ONLY, "clientProfiles", "{ \"profiles\": [] }"),
                    level(TLS_ONLY, "clientPolicies", "{ \"policies\": [] }"),
                    new Fault(
                            "\"clientId\": \"docvault-web\"",
                            "\"clientId\": \"docvault-web\", \"protocolMappers\": []",
                            "docvault-web: it changes its tokens"),
                    new Fault(
                            "\"clientScopes\": [",
                            "\"clientScopes\": [{ \"name\": \"acr\" },",
                            OWN_SCOPES),
                    new Fault(
                            "\"name\": \"offline_access\",\n      \"description\"",
                            "\"name\": \"TEST\",\n      \"description\"",
                            OWN_SCOPES),
                    new Fault(
                            "\"protocol\": \"openid-connect\"\n    }\n  ],\n  \"clients\"",
                            "\"protocol\": \"openid-connect\", \"protocolMappers\": []\n    }\n  ],"
                                    + "\n  \"clients\"",
                            OWN_SCOPES),
                    new Fault("\"@OIDC_WEB@\"", "\"TEST\"", "a secret: secret"),
                    new Fault("Login of people", "TEST".repeat(8), "a secret: description"),
                    new Fault(
                            "https://@PUBLIC_HOST_PORT@/\"",
                            "http://@PUBLIC_HOST_PORT@/\"",
                            "an address without TLS: post.logout.redirect.uris"),
                    new Fault("/auth/callback", "/auth/*", "a wildcard: redirectUris"),
                    new Fault(
                            "/auth/callback",
                            "/auth/TEST",
                            "docvault-web: other addresses than those of the app"),
                    new Fault(
                            "\"directAccessGrantsEnabled\": false",
                            "\"directAccessGrantsEnabled\": true",
                            "docvault-web: directAccessGrantsEnabled must be false"),
                    new Fault(
                            "\"directGrantFlow\": \"docvault-no-password-grant\"",
                            "\"directGrantFlow\": \"direct grant\"",
                            "the realm permits the password grant"),
                    new Fault(
                            "\"pkce.code.challenge.method\"",
                            "\"TEST\"",
                            "docvault-web: PKCE with S256 is not required"),
                    new Fault(
                            "\"optionalClientScopes\": []",
                            "\"optionalClientScopes\": [\"offline_access\"]",
                            SCOPES),
                    new Fault("\"acr\", \"basic\"", "\"offline_access\", \"basic\"", SCOPES),
                    new Fault("\"acr\", \"basic\"", "\"basic\"", SCOPES),
                    new Fault(
                            "\"defaultClientScopes\": [\"acr\", \"basic\", \"profile\", \"roles\"],"
                                    + "\n      \"optionalClientScopes\": []",
                            "\"TEST\": []",
                            SCOPES),
                    new Fault(
                            "\"included.custom.audience\"",
                            "\"TEST\"",
                            "docvault-runner: the audience docvault-internal is missing"),
                    new Fault(
                            "\"auth-otp-form\"",
                            "\"TEST\"",
                            "the login flow does not always want both factors"),
                    new Fault(
                            "\"requirement\": \"REQUIRED\"",
                            "\"requirement\": \"CONDITIONAL\"",
                            "the login flow does not always want both factors"),
                    new Fault(
                            "\"defaultAction\": true",
                            "\"defaultAction\": false",
                            "a new user need not set up the second factor"),
                    new Fault(
                            "\"name\": \"default-roles-docvault\"",
                            "\"name\": \"TEST\", \"composites\": { \"realm\": [\"operator\"] }",
                            "a role that gives more roles: composites"),
                    new Fault(
                            "\"name\": \"default-roles-docvault\"",
                            "\"name\": \"operator\"",
                            "the default role of each user is another one"),
                    new Fault(
                            "\"name\": \"uma_authorization\"",
                            "\"name\": \"TEST\"",
                            "the realm has other roles"),
                    new Fault(
                            "\"clientId\": \"account\"",
                            "\"clientId\": \"TEST\"",
                            "the realm has other clients"),
                    new Fault(
                            "\"role\": \"sandbox-runner\"",
                            "\"role\": \"realm-management.manage-users\"",
                            "docvault-runner: other roles in its token"),
                    new Fault(
                            "\"kc-admin-api\",",
                            "",
                            "docvault-accounts: only docvault-accounts must have kc-admin-api"),
                    new Fault(
                            "\"defaultClientScopes\": [\"basic\", \"roles\"",
                            "\"defaultClientScopes\": [\"kc-admin-api\", \"basic\", \"roles\"",
                            "docvault-runner: only docvault-accounts must have kc-admin-api"),
                    new Fault("[\\\"manage\\\"]", "[\\\"manage\\\", \\\"view\\\"]", RIGHT),
                    new Fault(
                            "\"clients\": \"[\\\"docvault-accounts\\\"]\"",
                            "\"clients\": \"[\\\"docvault-web\\\"]\"",
                            RIGHT),
                    new Fault(
                            "\"type\": \"client\"",
                            "\"type\": \"client\", \"logic\": \"NEGATIVE\"",
                            RIGHT),
                    new Fault(
                            "\"policies\": [",
                            "\"policyEnforcementMode\": \"PERMISSIVE\", \"policies\": [",
                            RIGHT),
                    new Fault(
                            "\"authorizationServicesEnabled\": true",
                            "\"authorizationServicesEnabled\": true, \"secret\": \"@OIDC_WEB@\"",
                            RIGHT),
                    new Fault(
                            "\"adminPermissionsEnabled\": true",
                            "\"adminPermissionsEnabled\": false",
                            RIGHT),
                    new Fault(
                            "\"fullScopeAllowed\": false",
                            "\"fullScopeAllowed\": true",
                            "docvault-web: its tokens hold each role of a user"),
                    new Fault(
                            "\"registrationAllowed\": false",
                            "\"registrationAllowed\": true",
                            "registrationAllowed must be false"),
                    new Fault(
                            "\"ssoSessionMaxLifespan\": 36000",
                            "\"ssoSessionMaxLifespan\": 43200",
                            "ssoSessionMaxLifespan must be 36000"));

    @Override
    Rule rule() {
        String text = Repository.ofThisBuild().text(PATH);
        return new Rule(
                "T-ARC-19",
                RealmTemplateTest::check,
                FAULTS.stream()
                        .map(fault -> new PlantedFault(PATH, text.replace(fault.from, fault.to)))
                        .toList(),
                List.of());
    }

    @Test
    void eachFaultHasItsOwnFinding() {
        Repository repository = Repository.ofThisBuild();
        for (Fault fault : FAULTS) {
            String changed = repository.text(PATH).replace(fault.from, fault.to);
            List<String> found = texts(repository.with(PATH, changed));
            assertTrue(found.contains(fault.finding), () -> fault + " gives only " + found);
        }
    }

    @Test
    void theSessionMaximumIsTheOneOfTheService() {
        Repository repository = Repository.ofThisBuild();
        String text = "docvault:\n  session:\n    login-max: %s\n";

        assertEquals(
                List.of(LOGIN_MAX + " and part 09, section 11.2 have different times"),
                texts(repository.with(CONFIGURATION, text.formatted("8h"))));
        assertEquals(List.of(), texts(repository.with(CONFIGURATION, text.formatted("10h"))));
        assertEquals(List.of(), texts(repository.with(CONFIGURATION, text.formatted("PT600M"))));
    }

    private static List<String> texts(Repository repository) {
        return check(repository).stream().map(Finding::text).toList();
    }

    private static List<Finding> check(Repository repository) {
        Matcher times = times(repository);
        Duration loginMax = Duration.ofHours(Long.parseLong(times.group(2)));
        Map<String, String> settings = new TreeMap<>(settings());
        settings.put(
                "ssoSessionIdleTimeout",
                String.valueOf(Duration.ofMinutes(Long.parseLong(times.group(1))).toSeconds()));
        settings.put("ssoSessionMaxLifespan", String.valueOf(loginMax.toSeconds()));
        List<String> problems =
                new ArrayList<>(
                        RealmTemplate.read(repository.text(PATH)).problems(Map.copyOf(settings)));
        for (YamlKeys.Entry entry : YamlKeys.read(repository.code(CONFIGURATION))) {
            if (entry.key().equals(LOGIN_MAX) && !time(entry.value()).equals(loginMax)) {
                problems.add(LOGIN_MAX + " and part 09, section 11.2 have different times");
            }
        }
        return problems.stream().map(problem -> new Finding(PATH, 1, problem)).toList();
    }

    /** The row "Login session idle / max" of part 09, section 11.2. */
    private static Matcher times(Repository repository) {
        for (SpecSection.Row row : SpecSection.of(repository, PART_09, "### 11.2 ").rows()) {
            Matcher times = IDLE_AND_MAX.matcher(row.cells().get(1));
            if (row.cells().getFirst().startsWith("Login session idle / max") && times.matches()) {
                return times;
            }
        }
        throw new IllegalStateException(PART_09 + " has no times of the login session");
    }

    /** The other values of the table there. The live test shows that Keycloak takes them. */
    private static Map<String, String> settings() {
        return Map.ofEntries(
                Map.entry("sslRequired", "all"),
                Map.entry("registrationAllowed", "false"),
                Map.entry("resetPasswordAllowed", "false"),
                Map.entry("rememberMe", "false"),
                Map.entry(
                        "passwordPolicy",
                        "length(12) and notUsername(undefined) and"
                                + " passwordBlacklist(refused-passwords.txt)"),
                Map.entry("bruteForceProtected", "true"),
                Map.entry("permanentLockout", "false"),
                Map.entry("failureFactor", "10"),
                Map.entry("accessTokenLifespan", "300"),
                Map.entry("revokeRefreshToken", "true"),
                Map.entry("refreshTokenMaxReuse", "0"),
                Map.entry("eventsEnabled", "true"),
                Map.entry("eventsExpiration", "2592000"),
                Map.entry("eventsListeners", "[]"),
                Map.entry("supportedLocales", "[de, en]"));
    }

    /** Quarkus reads "10h" and "PT10H". */
    private static Duration time(String value) {
        String text = value.toUpperCase(Locale.ROOT);
        return Duration.parse(text.startsWith("P") ? text : "PT" + text);
    }
}
