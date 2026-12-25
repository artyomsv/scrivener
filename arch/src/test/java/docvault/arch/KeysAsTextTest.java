package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.JavaFile.Part;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-37: a key or secret is never a text, because nobody can overwrite a String. It is also no
 * bare value of a record without an own toString() (part 01, section 19). The rule reads the
 * modules that may use vault-crypto; no other one can hold a key of the vault. It knows a key by
 * its name. A name that only looks like a key gets an exception with a reason.
 */
@Covers("NFR-62")
class KeysAsTextTest extends ArchitectureTest {

    private static final Pattern PRODUCT =
            Pattern.compile("(?:" + String.join("|", modules()) + ")/src/main/java/.+\\.java");

    /** A public key is no secret, and a locked or sealed one opens nothing. */
    private static final String KEY_NAME =
            "(?!\\w*[pP]ublicKeys?\\b|(?:locked|sealed)[A-Z])"
                    + "(?:[a-z]\\w*(?:Key|Secret)s?|secrets?|vaultCode)\\b";

    /** In all other places "key" alone is mostly the name of an entry. */
    private static final String KEY_NAME_IN_CRYPTO = "(?:" + KEY_NAME + "|keys?\\b)";

    /** Also a list or an array of texts, and a method that gives one. */
    private static final String TEXT =
            "\\b(?:String|CharSequence|StringBuilder)\\b(?:\\s*(?:>|\\[\\s*\\]|\\.\\.\\.))*\\s+";

    private static final Pattern HOLDER = Pattern.compile("\\bKeyBytes\\b");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-37",
                KeysAsTextTest::check,
                List.of(
                        fault("class A { private final String unlockKey; }"),
                        fault("class A { void a(String sessionSecret) {} }"),
                        fault("class A { String dataKey() { return null; } }"),
                        fault("class A { void a() { String vaultCode = b(); } }"),
                        fault("class A { Optional<String> secret; }"),
                        fault("class A { void a(String... vaultKeys) {} }"),
                        fault("class A { void a(CharSequence resultSecret) {} }"),
                        crypto("class A { void a(String key) {} }"),
                        crypto("record A(byte[] key) {}"),
                        fault("record A(UUID id, byte[] unlockKey) {}"),
                        fault("record A(List<byte[]> dataKeys) { void a() {} }"),
                        fault(
                                "record A(byte[] dataKey) { public String toString() {"
                                        + " return b(dataKey); } }")),
                List.of(
                        new Allowed(
                                "vault-service/src/main/java/docvault/service/account/LoginSecret.java",
                                "the key secret is a text",
                                "Quarkus takes the secret of the login client only as a text. It"
                                        + " opens no vault, and no log shows it"),
                        new Allowed(
                                "vault-service/src/main/java/docvault/service/storage/StorageKey.java",
                                "the key secret is a text",
                                "The client of the object store takes the S3 key only as a text."
                                        + " It opens no vault, and its record does not show it")));
    }

    private static Set<String> modules() {
        return Set.of(Modules.VAULT_CRYPTO, Modules.VAULT_SERVICE, "agent");
    }

    private static PlantedFault fault(String code) {
        return new PlantedFault("vault-service/src/main/java/docvault/test/A.java", code + "\n");
    }

    private static PlantedFault crypto(String code) {
        return new PlantedFault("vault-crypto/src/main/java/docvault/test/A.java", code + "\n");
    }

    @Test
    void theModulesAreThoseThatMayUseVaultCrypto() {
        Set<String> found = new TreeSet<>(Set.of(Modules.VAULT_CRYPTO));
        Modules.TABLE.forEach((name, permitted) -> {
            if (permitted.modules().contains(Modules.VAULT_CRYPTO) && !name.equals("stack-tests")) {
                found.add(name);
            }
        });

        assertEquals(new TreeSet<>(modules()), found);
    }

    @Test
    void otherNamesAndTheHolderOfKeysAreNoFault() {
        String good =
                """
                /** A String unlockKey in a comment. */
                class A {
                    private static final String KEY = "String unlockKey";
                    private final KeyBytes unlockKey;
                    void a(String key, String keyNumber, String monkey, String publicKey) {}
                    record B(KeyBytes dataKey, List<KeyBytes> dataKeys, byte[] publicKey) {}
                    record C(byte[] lockedKey, byte[] sealedVaultKey, byte[] methodPublicKey) {}
                    record D(byte[] unlockKey) {
                        @Override
                        public String toString() {
                            return "D[unlockKey " + unlockKey.length + "]";
                        }
                    }
                }
                """;
        Repository repository =
                Repository.empty()
                        .with(fault("").path(), good)
                        .with("vault-service/src/test/java/A.java", "class A { String dataKey; }")
                        .with("pack-api/src/main/java/A.java", "class A { String nameKey; }");

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.pathsEndingWith(".java")) {
            if (PRODUCT.matcher(path).matches()) {
                boolean inCrypto = path.startsWith(Modules.VAULT_CRYPTO + "/");
                String name = inCrypto ? KEY_NAME_IN_CRYPTO : KEY_NAME;
                findings.addAll(texts(path, repository.text(path), name));
                findings.addAll(records(path, repository.text(path), Pattern.compile(name)));
            }
        }
        return findings;
    }

    private static List<Finding> texts(String path, String text, String name) {
        List<Finding> findings = new ArrayList<>();
        String code = Comments.removeWithTexts(text);
        Matcher key = Pattern.compile(TEXT + "(" + name + ")").matcher(code);
        while (key.find()) {
            String fault = "the key " + key.group(1) + " is a text";
            findings.add(Finding.at(path, code, key.start(1), fault));
        }
        return findings;
    }

    private static List<Finding> records(String path, String text, Pattern name) {
        List<Finding> findings = new ArrayList<>();
        JavaFile file = JavaFile.read(text);
        for (Part type : file.types()) {
            if (!type.head().word().equals("record")) {
                continue;
            }
            for (String field : ContentRecordsTest.fields(file.parameters(type))) {
                String fieldName = field.substring(field.lastIndexOf(' ') + 1);
                if (name.matcher(fieldName).matches()
                        && !HOLDER.matcher(field).find()
                        && !ownTextHides(file, type, fieldName)) {
                    String fault = "the record shows the key " + fieldName;
                    findings.add(new Finding(path, file.firstLine(type), fault));
                }
            }
        }
        return findings;
    }

    /** The length of an array is harmless. */
    private static boolean ownTextHides(JavaFile file, Part type, String field) {
        Pattern shown = Pattern.compile("\\b" + field + "\\b(?!\\s*\\.\\s*length\\b)");
        return file.methods().stream()
                .filter(part -> type.head().equals(part.head().owner()))
                .filter(part -> part.head().name().equals("toString"))
                .filter(part -> file.parameters(part).isBlank())
                .anyMatch(part -> !shown.matcher(file.body(part)).find());
    }
}
