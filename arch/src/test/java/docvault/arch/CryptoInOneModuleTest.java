package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-04: only vault-crypto uses Tink and javax.crypto. The classes for TLS are the one
 * exception; Java has them in javax.net.ssl, which the pattern does not name. In docproc only the
 * file crypto.py imports a library for crypto.
 */
@Covers("NFR-06")
class CryptoInOneModuleTest extends ArchitectureTest {

    private static final Pattern CRYPTO =
            Pattern.compile("\\bcom\\.google\\.crypto\\.tink\\.|\\bjavax\\.crypto\\.");

    private static final Pattern PYTHON_CRYPTO =
            Pattern.compile(
                    "^\\s*(?:import|from)\\s+(?:.*,\\s*)?(?:tink|cryptography|Crypto|nacl)\\b");

    private static final String PYTHON_HOME = "docproc/docproc/crypto.py";

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-04",
                CryptoInOneModuleTest::check,
                List.of(
                        fault("import com.google.crypto.tink.Aead;"),
                        fault("import javax.crypto.Cipher;"),
                        fault("import javax.crypto.*;"),
                        fault("import static javax.crypto.Cipher.getInstance;"),
                        fault("class A { javax.crypto.Mac a; }"),
                        fault("class A { String a = \"javax.crypto.Cipher\"; }"),
                        python("import tink"),
                        python("import json, tink"),
                        python("    from tink import aead"),
                        python("from cryptography.hazmat import primitives")),
                List.of());
    }

    private static PlantedFault fault(String code) {
        return new PlantedFault("TEST-module/src/main/java/docvault/test/A.java", code + "\n");
    }

    private static PlantedFault python(String code) {
        return new PlantedFault("docproc/docproc/test.py", code + "\n");
    }

    @Test
    void tlsAndTheCryptoModuleAreNoFault() {
        Repository repository =
                Repository.empty()
                        .with("gateway/A.java", "import javax.net.ssl.SSLContext;\n")
                        .with("gateway/B.java", "/** Not {@link javax.crypto.Cipher}. */\n")
                        .with("vault-crypto/A.java", "import javax.crypto.Mac;\n")
                        .with("docproc/docproc/a.py", "from docproc import crypto\n")
                        .with(PYTHON_HOME, "import tink\n");

        assertEquals(List.of(), check(repository));
    }

    /** The rules in arch hold planted faults as text. T-ARC-01 permits no library there. */
    private static List<Finding> check(Repository repository) {
        List<String> others =
                repository.pathsEndingWith(".java", ".kt").stream()
                        .filter(path -> !path.startsWith("vault-crypto/"))
                        .filter(path -> !path.startsWith("arch/"))
                        .toList();
        List<String> python =
                repository.pathsEndingWith(".py").stream()
                        .filter(path -> !path.equals(PYTHON_HOME))
                        .toList();
        List<Finding> findings = new ArrayList<>(repository.find(CRYPTO, others));
        findings.addAll(repository.find(PYTHON_CRYPTO, python));
        return findings;
    }
}
