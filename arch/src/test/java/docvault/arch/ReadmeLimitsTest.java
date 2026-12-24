package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.LimitList.Amount;
import docvault.arch.LimitList.Limit;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-ARC-14: a limit has the default of README, section 14, and a configuration key is one of
 * sections 13.2 and 14. A constant stands below a comment with the number of its limit.
 */
class ReadmeLimitsTest extends ArchitectureTest {

    private static final String JAVA = "TEST-module/src/main/java/docvault/test/A.java";
    private static final String YAML = "TEST-module/src/main/resources/application.yml";

    private static final Pattern PRODUCT_JAVA =
            Pattern.compile("(?!(?:arch|fake-ai)/)[^/]+/src/main/java/.+\\.java");

    private static final Pattern CONFIGURATION =
            Pattern.compile("[^/]+/src/main/resources/application[\\w-]*\\.ya?ml");

    /** A comment that starts with the number, up to the end of its last line. */
    private static final Pattern NUMBER =
            Pattern.compile(
                    "(?m)^[ \\t]*(?://[ \\t]*(L\\d+)\\b.*|/\\*\\*?\\s*(?:\\*\\s*)?(L\\d+)\\b"
                            + "(?s:.*?)\\*/[ \\t]*)\\n");

    private static final Pattern CONSTANT =
            Pattern.compile("[ \\t]*" + JavaConstants.DECLARATION + "[ \\t]*\\n");

    private static final Pattern PROPERTY =
            Pattern.compile(
                    "@ConfigProperty\\s*\\(\\s*name\\s*=\\s*\"([^\"]+)\"\\s*,"
                            + "\\s*defaultValue\\s*=\\s*\"([^\"]*)\"");

    private static final Pattern MAPPING =
            Pattern.compile("@ConfigMapping\\s*\\(\\s*prefix\\s*=\\s*\"([^\"]+)\"");

    private static final Pattern MAPPED =
            Pattern.compile("@WithDefault\\(\"([^\"]*)\"\\)\\s*[\\w.<>]+\\s+(\\w+)\\s*\\(\\s*\\)");

    private static final Pattern FROM_OUTSIDE = Pattern.compile("\\$\\{[^:}]+(?::(.*))?}");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-14",
                ReadmeLimitsTest::check,
                List.of(
                        java("    // L31\n    static final Duration A = Duration.ofMinutes(29);\n"),
                        java("    /** L25. TEST. */\n    static final int A = 201;\n"),
                        java("    // L99\n    static final int A = 0;\n"),
                        java(
                                "    @ConfigProperty(name = \"docvault.session.idle\","
                                        + " defaultValue = \"16m\") Duration idle;\n"),
                        java(
                                """
                                    @ConfigMapping(prefix = "docvault.key-change") interface B {
                                    @WithDefault("501")
                                    int batch();
                                    }
                                """),
                        new PlantedFault(YAML, "docvault:\n  session:\n    idle: 16m\n"),
                        new PlantedFault(YAML, "docvault:\n  test-key: 0\n")),
                List.of());
    }

    private static PlantedFault java(String body) {
        return new PlantedFault(JAVA, "class A {\n" + body + "}\n");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "    // L31\n    static final Duration A = Duration.ofSeconds(30 * 60);\n",
                """
                    // L33
                    public static final Duration A = Duration.ofSeconds(15);
                    public static final Duration B = Duration.ofSeconds(90);
                """,
                "    // L33\n    static final Duration B = Duration.ofSeconds(90);\n",
                """
                    // L41
                    static final int A =
                            4 * M;

                    private static final int M = 1024 * 1024;
                """,
                "    // L39\n    static final long A = 1_000_000_000L / 2;\n",
                """
                    /**
                     * L25, TEST.
                     */
                    static final int A = 200;

                    static final int OTHER = 0;
                """,
                "    // See L31\n    static final int OTHER = 0;\n",
                """
                    @ConfigProperty(name = "docvault.jobs.pause", defaultValue = "30s")
                    Duration a;
                """,
                """
                    @ConfigMapping(prefix = "docvault.jobs") interface B {
                        @WithDefault("4M")
                        MemorySize maxPacket();
                        @WithDefault("0")
                        int other();
                    }
                """
            })
    void theDefaultInJavaIsNoFault(String body) {
        assertEquals(List.of(), in(java(body)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                """
                    // L33
                    static final Duration B = Duration.ofSeconds(90);
                    static final Duration A = Duration.ofSeconds(15);
                """,
                "    // L41\n    static final int A = 4_000_000;\n",
                "    // L41\n    static final int A = Other.SIZE + 1;\n",
                "    // L70\n    // L98\n    static final int A = 0;\n"
            })
    void anotherDefaultInJavaIsOneFinding(String body) {
        assertEquals(1, in(java(body)).size(), body);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "docvault:\n  session:\n    idle: 15m\n    total: PT60M\n    warning: 120",
                "docvault.checks.ttl: \"2M\" # TEST-comment",
                "docvault:\n  retention:\n    deletion-wait: 7d\n    jobs: ${TEST_DAYS:30d}",
                "docvault:\n  upload:\n    max-bytes: 50000000\n    max-vault-pages: 25000",
                "docvault:\n  web:\n    max-json: 1M\n  runner:\n    docproc:\n      cpus: 4",
                "docvault:\n  ai:\n    month-limit: 20\n  brand:\n    name: ${TEST_NAME}",
                "\"%test\":\n  docvault:\n    session:\n      idle: 5s",
                "quarkus:\n  session:\n    idle: 5s"
            })
    void theDefaultInTheConfigurationIsNoFault(String text) {
        assertEquals(List.of(), in(new PlantedFault(YAML, text + "\n")));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "docvault:\n  session:\n    idle: 15",
                "docvault:\n  session:\n    idle: ${TEST_IDLE}",
                "docvault:\n  retention:\n    jobs: ${TEST_DAYS:31d}",
                "docvault:\n  upload:\n    max-bytes: 50M",
                "docvault:\n  jobs:\n    lease: 15s",
                "\"%prod\":\n  docvault:\n    session:\n      idle: 5s",
                "\"%test\":\n  docvault:\n    test-key: 0",
                "docvault:\n  brand:\n    title: TEST"
            })
    void anotherDefaultOrKeyInTheConfigurationIsOneFinding(String text) {
        assertEquals(1, in(new PlantedFault(YAML, text + "\n")).size(), text);
    }

    private static List<Finding> in(PlantedFault file) {
        return check(
                Repository.empty()
                        .with(NameLists.README, Repository.ofThisBuild().text(NameLists.README))
                        .with(file.path(), file.text()));
    }

    private static List<Finding> check(Repository repository) {
        LimitList limits = LimitList.read(repository);
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.paths()) {
            if (PRODUCT_JAVA.matcher(path).matches()) {
                String code = repository.code(path);
                findings.addAll(constants(path, repository.text(path), code, limits));
                findings.addAll(annotations(path, code, limits));
            } else if (CONFIGURATION.matcher(path).matches()) {
                findings.addAll(configuration(path, repository.code(path), limits));
            }
        }
        return findings;
    }

    private static List<Finding> constants(
            String path, String text, String code, LimitList limits) {
        List<Finding> findings = new ArrayList<>();
        JavaConstants constants = new JavaConstants(code);
        Matcher comment = NUMBER.matcher(text);
        while (comment.find()) {
            String number = comment.group(1) == null ? comment.group(2) : comment.group(1);
            Optional<Limit> limit = limits.limit(number);
            if (limit.isEmpty()) {
                String fault = number + " is no limit of README, section 14";
                findings.add(Finding.at(path, text, comment.start(), fault));
                continue;
            }
            List<Amount> left = limit.get().amounts();
            Matcher constant = CONSTANT.matcher(code).region(comment.end(), code.length());
            while (constant.lookingAt()) {
                int place = placeOf(constants.valueOf(constant.group(2)), left);
                if (place < 0) {
                    String fault = constant.group(1) + " is not " + number + " of the README: ";
                    findings.add(
                            Finding.at(path, code, constant.start(1), fault + limit.get().text()));
                } else {
                    left = left.subList(place + 1, left.size());
                }
                constant.region(constant.end(), code.length());
            }
        }
        return findings;
    }

    /** The place of this value, or -1. The amounts of one limit stand in its order. */
    private static int placeOf(Optional<BigDecimal> value, List<Amount> amounts) {
        for (int index = 0; index < amounts.size(); index++) {
            BigDecimal amount = amounts.get(index).number();
            if (value.filter(number -> number.compareTo(amount) == 0).isPresent()) {
                return index;
            }
        }
        return -1;
    }

    /** Only the direct methods of a mapping are read, not those of an interface inside of it. */
    private static List<Finding> annotations(String path, String code, LimitList limits) {
        List<Finding> findings = new ArrayList<>();
        Matcher property = PROPERTY.matcher(code);
        while (property.find()) {
            limits.wrongDefault(property.group(1), property.group(2))
                    .map(fault -> Finding.at(path, code, property.start(), fault))
                    .ifPresent(findings::add);
        }
        Matcher mapping = MAPPING.matcher(code);
        if (mapping.find()) {
            Matcher mapped = MAPPED.matcher(code);
            while (mapped.find()) {
                String name = mapped.group(2).replaceAll("([A-Z])", "-$1").toLowerCase(Locale.ROOT);
                limits.wrongDefault(mapping.group(1) + "." + name, mapped.group(1))
                        .map(fault -> Finding.at(path, code, mapped.start(), fault))
                        .ifPresent(findings::add);
            }
        }
        return findings;
    }

    /** A test may use other limits, but no other keys. */
    private static List<Finding> configuration(String path, String code, LimitList limits) {
        List<Finding> findings = new ArrayList<>();
        for (YamlKeys.Entry entry : YamlKeys.read(code)) {
            String key = entry.key().replaceFirst("^%[\\w-]+\\.", "");
            if (!key.startsWith(LimitList.PREFIX)) {
                continue;
            }
            if (!limits.knows(key)) {
                String fault = key + " is no key of README, sections 13.2 and 14";
                findings.add(new Finding(path, entry.line(), fault));
            } else if (!entry.key().startsWith("%test.")) {
                Matcher outside = FROM_OUTSIDE.matcher(entry.value());
                String value = outside.matches() ? outside.group(1) : entry.value();
                limits.wrongDefault(key, value == null ? "" : value)
                        .map(fault -> new Finding(path, entry.line(), fault))
                        .ifPresent(findings::add);
            }
        }
        return findings;
    }
}
