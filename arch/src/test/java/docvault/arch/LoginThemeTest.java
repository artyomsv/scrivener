package docvault.arch;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * T-ARC-45: the theme of the login pages (part 09, section 11.3). It takes nothing from another
 * address, has no script and never switches off the escaping of Keycloak. ci/test-keycloak-realm.sh
 * loads it into a real server.
 */
@Covers("NFR-65")
class LoginThemeTest extends ArchitectureTest {

    private static final String THEME = "deploy/keycloak/theme/";
    private static final String LOGIN = THEME + "docvault/login/";
    private static final String TOKENS = LOGIN + "resources/css/tokens.css";
    private static final String MARK = LOGIN + "resources/img/favicon.svg";
    private static final String LICENCE = LOGIN + "resources/fonts/archivo.txt";
    private static final String ENGLISH = LOGIN + "messages/messages_en.properties";
    private static final String GERMAN = LOGIN + "messages/messages_de.properties";
    private static final String PAGE = LOGIN + "login-config-totp.ftl";
    private static final String FIELDS = LOGIN + "field.ftl";
    private static final String STYLES = LOGIN + "resources/css/docvault.css";
    private static final String COMPOSE = "deploy/local/compose.yml";

    /** The copy, and where its original is. */
    private static final Map<String, String> COPIES =
            Map.of(
                    TOKENS, "design/brand/tokens.css",
                    MARK, "design/brand/favicon.svg",
                    LICENCE, "ui/public/licences/archivo.txt");

    /** Another kind of file needs a look at this rule first. A script would be one. */
    private static final Pattern FILE =
            Pattern.compile(".+\\.(?:ftl|properties|css|svg|woff2|txt)");

    private static final Pattern FORBIDDEN =
            Pattern.compile(
                    "(?i)//[a-z0-9]|@import|<script|javascript:|\\bon[a-z]+\\s*=|^scripts"
                            + "|no_?esc|no_?auto_?esc|outputformat|\\?interpret|\\?eval");

    /** Equal, so nobody learns that a login has to wait. */
    private static final List<String> WRONG_CODE =
            List.of(
                    "invalidTotpMessage",
                    "accountTemporarilyDisabledMessageTotp",
                    "accountPermanentlyDisabledMessageTotp");

    @Override
    Rule rule() {
        Repository repository = Repository.ofThisBuild();
        String page = repository.text(PAGE);
        String german = repository.text(GERMAN);
        return new Rule(
                "T-ARC-45",
                LoginThemeTest::check,
                List.of(
                        new PlantedFault(TOKENS, ":root { --TEST: 0; }\n"),
                        new PlantedFault(MARK, "<svg></svg>\n"),
                        new PlantedFault(LOGIN + "resources/js/TEST.js", "let test = 0;\n"),
                        new PlantedFault(PAGE, page + "${msg(\"TEST\")?no_esc}\n"),
                        new PlantedFault(PAGE, page + "<#noautoesc>TEST</#noautoesc>\n"),
                        new PlantedFault(FIELDS, "${msg(\"TEST\")?no_esc}\n"),
                        new PlantedFault(PAGE, page + "<script>TEST</script>\n"),
                        new PlantedFault(PAGE, page + "<b onclick=\"TEST\">TEST</b>\n"),
                        new PlantedFault(STYLES, "b { background: url(https://canary.test/); }\n"),
                        new PlantedFault(STYLES, "b { background: url(//canary.test/); }\n"),
                        new PlantedFault(GERMAN, german + "TEST=TEST\n"),
                        new PlantedFault(
                                GERMAN, german.replaceFirst("invalidTotpMessage=", "$0TEST ")),
                        new PlantedFault(
                                COMPOSE,
                                repository
                                        .text(COMPOSE)
                                        .replaceFirst("DOCVAULT_BRAND_NAME: ", "$0TEST "))),
                List.of());
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.paths()) {
            if (path.startsWith(THEME) && !FILE.matcher(path).matches()) {
                findings.add(new Finding(path, 1, "another kind of file"));
            }
        }
        COPIES.forEach((copy, original) -> {
            if (!repository.text(copy).equals(repository.text(original))) {
                findings.add(new Finding(copy, 1, "not equal to " + original));
            }
        });
        // "code" would take an address without "https:" for a comment.
        for (String path :
                List.of(PAGE, FIELDS, STYLES, ENGLISH, GERMAN, LOGIN + "theme.properties")) {
            findings.addAll(forbidden(path, repository.text(path)));
        }
        checkTexts(repository, findings);
        checkName(repository, findings);
        return findings;
    }

    private static List<Finding> forbidden(String path, String text) {
        List<Finding> findings = new ArrayList<>();
        String[] lines = text.split("\n", -1);
        for (int index = 0; index < lines.length; index++) {
            if (FORBIDDEN.matcher(lines[index]).find()) {
                findings.add(new Finding(path, index + 1, "forbidden: " + lines[index].strip()));
            }
        }
        return findings;
    }

    private static void checkTexts(Repository repository, List<Finding> findings) {
        Map<String, String> english = texts(repository.text(ENGLISH));
        Map<String, String> german = texts(repository.text(GERMAN));
        if (!english.keySet().equals(german.keySet())) {
            findings.add(new Finding(GERMAN, 1, "other keys than in English"));
        }
        if (WRONG_CODE.stream().map(english::get).distinct().count() != 1) {
            findings.add(new Finding(ENGLISH, 1, "a wrong code has more than one text"));
        }
        if (WRONG_CODE.stream().map(german::get).distinct().count() != 1) {
            findings.add(new Finding(GERMAN, 1, "a wrong code has more than one text"));
        }
    }

    private static Map<String, String> texts(String file) {
        Map<String, String> texts = new TreeMap<>();
        for (String line : file.split("\n", -1)) {
            String[] parts = line.split("=", 2);
            if (parts.length == 2 && !line.startsWith("#")) {
                texts.put(parts[0], parts[1]);
            }
        }
        return texts;
    }

    /** The user comes from a page of the app with this name. */
    private static void checkName(Repository repository, List<Finding> findings) {
        YamlNode services = YamlNode.read(repository.text(COMPOSE)).at("services");
        String login = name(services, "keycloak");
        if (login.isBlank() || !login.equals(name(services, "vault-service"))) {
            findings.add(new Finding(COMPOSE, 1, "keycloak and vault-service have other names"));
        }
    }

    private static String name(YamlNode services, String service) {
        return services.at(service).at("environment").at("DOCVAULT_BRAND_NAME").text();
    }
}
