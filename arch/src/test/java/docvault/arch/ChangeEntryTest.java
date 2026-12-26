package docvault.arch;

import docvault.arch.JavaFile.Part;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * T-ARC-42: a write to a table of the change feed also tells the feed (part 03, section 12.1).
 * Without the entry, another browser of the user shows old data, and no other test is red.
 *
 * <p>The rule sees that the method calls "changed", or a method of its class that does. It does not
 * see whether the kind is the right one, and it does not see the rows that a foreign key deletes. A
 * write whose caller tells the feed is in the list of exceptions, with the name of the caller.
 */
class ChangeEntryTest extends ArchitectureTest {

    private static final String MAIN = "vault-service/src/main/java/docvault/service/";

    private static final String KINDS = MAIN + "db/ChangeKind.java";

    private static final String FILE = MAIN + "test/dao/TestDao.java";

    private static final Pattern KIND = Pattern.compile("(?m)^ +([A-Z_]+)\\(Versions\\.\\w+\\)");

    /** The kinds whose table has another name. All others have the name of their table. */
    private static final Map<String, String> TABLES =
            Map.of("account", "app_user", "ai_use", "ai_month");

    private static final Pattern CONSTANT =
            Pattern.compile("static\\s+final\\s+String\\s+(\\w+)\\s*=([^;]*);");

    private static final Pattern WRITE =
            Pattern.compile(
                    "\\b(?:INSERT\\s+INTO|MERGE\\s+INTO|UPDATE|DELETE\\s+FROM)\\s+(?:ONLY\\s+)?"
                            + "(\\w+\\.\\w+)",
                    Pattern.CASE_INSENSITIVE);

    private static final Pattern TELLS = Pattern.compile("\\.\\s*changed(?:Of)?\\s*\\(");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-42",
                ChangeEntryTest::check,
                List.of(
                        fault("vault.document", "void a(Tx tx) { tx.update(SQL); }"),
                        fault("vault.app_user", "void a(Tx tx) { tx.update(SQL); }"),
                        fault("vault.job", "void a(Tx tx) { b(tx, SQL); } void b(Tx tx) {}"),
                        fault(
                                "vault.job",
                                "void a(Tx tx) { tx.update(SQL); /* tx.changed(A); */ }"),
                        fault(
                                "vault.job",
                                "void a(Tx tx) { tx.update(SQL); tx.changed(A); }"
                                        + " void b(Tx tx) { tx.update(SQL); }"),
                        fault("vault.job", "void a(Tx tx) { tx.changed(A); }"),
                        new PlantedFault(
                                KINDS, "enum ChangeKind {\n    TEST_KIND(Versions.NONE)\n}")),
                exceptions());
    }

    private static PlantedFault fault(String table, String methods) {
        return new PlantedFault(
                FILE,
                "class TestDao { private static final String SQL = \"DELETE FROM %s\"; %s }"
                        .formatted(table, methods));
    }

    private static List<Allowed> exceptions() {
        String later = "no path calls it yet. The entry comes with artyomsv/scrivener#";
        String lock = "VaultLock tells it for each session that this gives back";
        String hidden = "no page shows this value";
        return List.of(
                entry("period/dao/PeriodDao", "UPDATE", later + "540"),
                entry("period/dao/PeriodDao", "DELETE", later + "541"),
                entry(
                        "document/dao/UploadDao",
                        "ADD",
                        "POST /api/uploads calls it. The entry comes with artyomsv/scrivener#268"),
                entry("document/dao/UploadDao", "UPDATE", later + "268"),
                entry("document/dao/UploadDao", "DELETE", later + "268"),
                entry("document/dao/DocumentDao", "ADD", later + "268"),
                entry("document/dao/DocumentDao", "UPDATE", later + "268"),
                entry("document/dao/DocumentDao", "DELETE", later + "268"),
                entry("period/dao/FrozenFilingDao", "ADD", later + "625"),
                entry("period/dao/FrozenFilingDao", "DELETE", later + "628"),
                entry("period/dao/FrozenFilingDao", "LOCK_AGAIN", "the copy stays the same"),
                entry("account/dao/UserDao", "CREATE", "no vault yet, so there is no ID to send"),
                entry("session/dao/VaultSessionDao", "ADD", "VaultSessions tells it"),
                entry("session/dao/VaultSessionDao", "DELETE", lock),
                entry("session/dao/VaultSessionDao", "DELETE_ALL", lock),
                entry("session/dao/VaultSessionDao", "DELETE_OF_LOGIN", lock),
                entry("session/dao/VaultSessionDao", "DELETE_TIMED_OUT", lock),
                entry(
                        "session/dao/VaultSessionDao",
                        "DELETE_OF_ANOTHER_LOGIN",
                        "SessionMismatch tells it"),
                entry("session/dao/VaultSessionDao", "KEEP_OPEN", "part 03 does not send it"),
                entry("session/dao/SessionListDao", "DELETE", lock),
                entry("session/dao/SessionKeyDao", "LOCK_AGAIN", hidden),
                entry("session/dao/SessionKeyDao", "DELETE_OTHERS", lock),
                entry("vault/dao/VaultDao", "SAVE_METHOD_LIST_CHECK", hidden),
                entry("vault/dao/VaultDao", "SAVE_CONTENT", hidden),
                entry("vault/dao/VaultDao", "RAISE_KEY_NUMBER", hidden),
                entry("vault/dao/VaultDao", "NEXT_EPOCH", "KeyChangeDao tells the key change"));
    }

    private static Allowed entry(String dao, String constant, String reason) {
        return new Allowed(MAIN + dao + ".java", quoted(constant), reason);
    }

    private static String quoted(String constant) {
        return "\"" + constant + "\"";
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        Set<String> tables = tablesWithAKind(repository, findings);
        for (String path : repository.pathsEndingWith(".java")) {
            if (path.startsWith(MAIN)) {
                addSilentWrites(repository, path, tables, findings);
            }
        }
        return findings;
    }

    /** A kind without a table of README is a finding: nobody can know what must tell it. */
    private static Set<String> tablesWithAKind(Repository repository, List<Finding> findings) {
        Set<String> known = NameLists.read(repository).tables();
        Set<String> tables = new HashSet<>();
        List<MatchResult> kinds = KIND.matcher(repository.code(KINDS)).results().toList();
        if (kinds.isEmpty()) {
            findings.add(new Finding(KINDS, 1, "has no kind that the rule can read"));
        }
        for (MatchResult kind : kinds) {
            String name = kind.group(1).toLowerCase(Locale.ROOT);
            String end = "." + TABLES.getOrDefault(name, name);
            Set<String> ofKind =
                    known.stream().filter(table -> table.endsWith(end)).collect(Collectors.toSet());
            if (ofKind.isEmpty()) {
                String text = kind.group(1) + " has no table";
                findings.add(Finding.at(KINDS, repository.code(KINDS), kind.start(1), text));
            }
            tables.addAll(ofKind);
        }
        return tables;
    }

    private static void addSilentWrites(
            Repository repository, String path, Set<String> tables, List<Finding> findings) {
        String code = repository.code(path);
        Matcher constant = CONSTANT.matcher(code);
        while (constant.find()) {
            Set<String> written =
                    WRITE.matcher(constant.group(2))
                            .results()
                            .map(write -> write.group(1).toLowerCase(Locale.ROOT))
                            .filter(tables::contains)
                            .collect(Collectors.toCollection(TreeSet::new));
            if (!written.isEmpty() && !isTold(repository.text(path), constant.group(1))) {
                String text =
                        quoted(constant.group(1)) + " writes " + written + " without an entry";
                findings.add(Finding.at(path, code, constant.start(1), text));
            }
        }
    }

    /** True when at least one method uses the constant, and each of them tells the feed. */
    private static boolean isTold(String text, String constant) {
        JavaFile file = JavaFile.read(text);
        Pattern use = Pattern.compile("\\b" + constant + "\\b");
        List<Part> users =
                file.methods().stream()
                        .filter(method -> use.matcher(file.body(method)).find())
                        .toList();
        return !users.isEmpty() && telling(file).containsAll(users);
    }

    /** The methods that call "changed", also through another method of the class. */
    private static Set<Part> telling(JavaFile file) {
        Set<Part> telling = new HashSet<>();
        Pattern calls = TELLS;
        int before = -1;
        while (telling.size() > before) {
            before = telling.size();
            Pattern now = calls;
            file.methods().stream()
                    .filter(method -> now.matcher(file.body(method)).find())
                    .forEach(telling::add);
            String names =
                    telling.stream()
                            .map(method -> method.head().name())
                            .distinct()
                            .collect(Collectors.joining("|"));
            // The name of a method of another object stands after a dot.
            calls =
                    names.isEmpty()
                            ? TELLS
                            : Pattern.compile("(?<![\\w.])(?:" + names + ")\\s*\\(");
        }
        return telling;
    }
}
