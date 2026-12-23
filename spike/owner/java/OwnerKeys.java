import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Prints site/java-keys.js: fixed TEST codes with the keys that Java makes from them.
 * It uses Hpke and VaultCode of the crypto part of spike 1, so it runs in a copy of that folder.
 */
final class OwnerKeys {
    private static final HexFormat HEX = HexFormat.of();
    private static final String ID = "00000000-0000-4000-8000-0000000000%02x";
    private static final int MORE_CODES = 10;

    private OwnerKeys() {}

    public static void main(String[] args) throws GeneralSecurityException {
        System.out.print("// Made by java/OwnerKeys.java. CI makes it again and compares each byte.\n"
                + "// The secrets are counting bytes. The codes and keys open nothing.\n"
                + "export const JAVA_KEYS = [\n");
        System.out.print(row("V12", VaultCode.VAULT_CODE, 0, 1, 2));
        System.out.print(row("V10", VaultCode.RECOVERY_KEY, 0, 1, 2));
        for (int i = 1; i <= MORE_CODES; i++) {
            String kind = i % 3 == 0 ? VaultCode.RECOVERY_KEY : VaultCode.VAULT_CODE;
            System.out.print(row("TEST-" + i, kind, 20 * i, 16 + i, 32 + i));
        }
        System.out.print("];\n");
    }

    private static String row(String name, String kind, int first, int vault, int method)
            throws GeneralSecurityException {
        byte[] secret = new byte[20];
        for (int i = 0; i < secret.length; i++) {
            secret[i] = (byte) (first + i);
        }
        UUID vaultId = UUID.fromString(ID.formatted(vault));
        UUID methodId = UUID.fromString(ID.formatted(method));
        String code = VaultCode.write(secret, kind);
        byte[] unlockKey = Hpke.unlockKey(secret, vaultId, kind);
        byte[] publicKey = Hpke.methodKeyPair(unlockKey, vaultId, methodId).publicKey();
        return """
                  {
                    name: '%s',
                    kind: '%s',
                    code: '%s',
                    vaultId: '%s',
                    methodId: '%s',
                    unlockKey: '%s',
                    publicKey: '%s',
                  },
                """.formatted(name, kind, code, vaultId, methodId, HEX.formatHex(unlockKey), HEX.formatHex(publicKey));
    }
}
