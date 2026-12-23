import com.google.crypto.tink.HybridDecrypt;
import com.google.crypto.tink.HybridEncrypt;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.RegistryConfiguration;
import com.google.crypto.tink.hybrid.HybridConfig;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Cipher;

/** Spike 1, steps 6 and 7 of part 10, section 19.1. See the README beside this folder. */
final class Spike {
    private static final HexFormat HEX = HexFormat.of();
    private static final int RANDOM_CODES = 100;

    // Inputs and results of part 01, section 21.2.
    private static final UUID VAULT = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID METHOD = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final UUID OTHER_METHOD = UUID.fromString("00000000-0000-4000-8000-000000000003");
    private static final byte[] SECRET = counting(0x00, 20);
    private static final byte[] VAULT_KEY = counting(0x40, 32);
    private static final byte[] V1_INFO = HEX.parseHex(
            "0016646f637661756c742f76312f756e6c6f636b2d6b6579"
                    + "001000000000000040008000000000000001"
                    + "000a5641554c545f434f4445");
    private static final byte[] V1 =
            HEX.parseHex("e71a44e2740ff5fb772d149e93d1ae4d4f8f61a2cc4085d733f3e4f1caf65a39");
    private static final byte[] V3A =
            HEX.parseHex("d62293266964871aecad843a7483e3309ecede1bc02207a184309d258669ccac");
    private static final byte[] V3B =
            HEX.parseHex("460722cb15e81db0109bae3775d31ccc35cc4ad986ca825d613ec80bca8c6d97");
    private static final byte[] V3C =
            HEX.parseHex("5de4e208734bf51a5baccb3367290e7a32e515e1e802f4ec278358be43b3f620");
    private static final byte[] V4 = HEX.parseHex(
            "0101729d6561d2f278f4d70a0410502f81249b75689a7b0dfeb4d489aed6d481e362d751e0a5eba711aaf33a3a71"
                    + "5609c391c60cb1a1584f68dcb7b6e3895dd2199d0bddbabfa77ec9c94e00529ea231a369");
    private static final String V12 = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM";

    /** One code with everything that both sides must make from it. */
    record Row(String name, UUID vaultId, UUID methodId, String code, String unlockKey, String publicKey) {}

    record Keys(String unlockKey, String publicKey) {}

    record BrowserResult(String browser, Map<String, Keys> firstLoad, Map<String, Keys> afterReload) {}

    private Spike() {}

    public static void main(String[] args) throws GeneralSecurityException, IOException {
        HybridConfig.register();
        printVersions();
        switch (args[0]) {
            case "vectors" -> vectors(Path.of(args[1]));
            case "codes" -> codes(Path.of(args[1]));
            case "compare" -> compare(Path.of(args[1]), Arrays.stream(args).skip(2).map(Path::of).toList());
            default -> throw new IllegalArgumentException("vectors, codes or compare");
        }
    }

    private static void printVersions() {
        System.out.println("Java " + System.getProperty("java.vm.version") + ", " + System.getProperty("java.vendor"));
        System.out.println("System " + System.getProperty("os.name") + " " + System.getProperty("os.version") + ", "
                + System.getProperty("os.arch"));
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            if (entry.endsWith(".jar")) {
                System.out.println("Library " + Path.of(entry).getFileName());
            }
        }
    }

    // --- E01-09

    private static void vectors(Path rfcFile) throws GeneralSecurityException, IOException {
        for (String name : Checks.run("own values", Spike::ownValues)) {
            System.out.println("same   " + name);
        }
        int entries = 0;
        for (JsonElement element : JsonParser.parseString(Files.readString(rfcFile)).getAsJsonArray()) {
            JsonObject entry = element.getAsJsonObject();
            if (entry.get("mode").getAsInt() == 0
                    && entry.get("kem_id").getAsInt() == 0x0020
                    && entry.get("kdf_id").getAsInt() == 0x0001
                    && entry.get("aead_id").getAsInt() == 0x0002) {
                entries++;
                int comparisons = Checks.run("RFC 9180", checks -> rfcValues(checks, entry)).size();
                System.out.println("same   RFC 9180 mode 0, KEM 0x0020, KDF 0x0001, AEAD 0x0002: " + comparisons
                        + " values, " + entry.getAsJsonArray("encryptions").size() + " messages, "
                        + entry.getAsJsonArray("exports").size() + " exports");
            }
        }
        if (entries == 0) {
            throw new GeneralSecurityException("No RFC 9180 entry for the fixed suite");
        }
        System.out.println("Each comparison also failed with its own planted fault.");
        System.out.println("RESULT E01-09: Tink opens values that are sealed to a derived key pair");
    }

    private static void ownValues(Checks checks) throws GeneralSecurityException {
        checks.same("V1 info", V1_INFO, Hpke.unlockKeyInfo(VAULT, VaultCode.VAULT_CODE));
        byte[] unlockKey = Hpke.unlockKey(SECRET, VAULT, VaultCode.VAULT_CODE);
        checks.same("V1 unlock key", V1, unlockKey);
        checks.same("V3a input for DeriveKeyPair", V3A, Hpke.methodKeyInput(unlockKey, VAULT, METHOD));
        Hpke.Pair pair = Hpke.methodKeyPair(unlockKey, VAULT, METHOD);
        checks.same("V3b private key", V3B, pair.privateKey());
        checks.same("V3c public key", V3C, pair.publicKey());
        checks.same("V12 vault code text", Hpke.ascii(V12), Hpke.ascii(VaultCode.write(SECRET, VaultCode.VAULT_CODE)));

        KeysetHandle handle = Hpke.importIntoTink(pair);
        HybridDecrypt opener = opener(handle);
        HybridEncrypt sealer = handle.getPublicKeysetHandle().getPrimitive(RegistryConfiguration.get(), HybridEncrypt.class);
        byte[] info = Hpke.sealMethodInfo(VAULT, METHOD, 1);
        byte[] text = Hpke.ascii("TEST-content");
        checks.same("Tink seals and opens with the imported pair", text, opener.decrypt(sealer.encrypt(text, info), info));

        byte[] sealed = Arrays.copyOfRange(V4, 2, V4.length);
        checks.same("V4 envelope bytes", new byte[] {1, 1}, Arrays.copyOf(V4, 2));
        checks.same("V4 opened by Tink gives the vault key", VAULT_KEY, opener.decrypt(sealed, info));
        Hpke.Pair sender = Hpke.deriveKeyPair(counting(0xe0, 32));
        checks.same("V4 made again", sealed, Hpke.sealWithFixedSender(sender, V3C, VAULT_KEY, info));

        Checks.Attempt right = () -> opener.decrypt(sealed, info);
        checks.refused("V4 with another epoch is refused", right,
                () -> opener.decrypt(sealed, Hpke.sealMethodInfo(VAULT, METHOD, 2)));
        checks.refused("V4 with another method is refused", right,
                () -> opener.decrypt(sealed, Hpke.sealMethodInfo(VAULT, OTHER_METHOD, 1)));
        byte[] changed = sealed.clone();
        changed[changed.length - 1] ^= 1;
        checks.refused("V4 with one changed bit is refused", right, () -> opener.decrypt(changed, info));
        checks.refused("V4 with another key pair is refused", right,
                () -> opener(Hpke.importIntoTink(sender)).decrypt(sealed, info));
        checks.refused("Import of a public key that does not fit is refused",
                () -> Hpke.importIntoTink(pair),
                () -> Hpke.importIntoTink(new Hpke.Pair(pair.privateKey(), sender.publicKey())));
    }

    /**
     * The messages of the file have check data, and Tink always uses empty check data. So Tink cannot open
     * them itself. Instead the steps of the RFC are compared with the file, and then Tink opens a message
     * that these compared steps made with the keys and the info of the file, and the other way round.
     */
    private static void rfcValues(Checks checks, JsonObject entry) throws GeneralSecurityException {
        Hpke.Pair receiver = Hpke.deriveKeyPair(hex(entry, "ikmR"));
        checks.same("skRm", hex(entry, "skRm"), receiver.privateKey());
        checks.same("pkRm", hex(entry, "pkRm"), receiver.publicKey());
        Hpke.Pair sender = Hpke.deriveKeyPair(hex(entry, "ikmE"));
        checks.same("skEm", hex(entry, "skEm"), sender.privateKey());
        checks.same("pkEm", hex(entry, "pkEm"), sender.publicKey());
        byte[] encapsulated = hex(entry, "enc");
        checks.same("enc", encapsulated, sender.publicKey());

        byte[] shared = Hpke.sharedSecret(receiver.privateKey(), encapsulated, encapsulated, receiver.publicKey());
        checks.same("shared_secret, receiver", hex(entry, "shared_secret"), shared);
        checks.same("shared_secret, sender", hex(entry, "shared_secret"),
                Hpke.sharedSecret(sender.privateKey(), receiver.publicKey(), encapsulated, receiver.publicKey()));
        byte[] info = hex(entry, "info");
        Hpke.Schedule schedule = Hpke.schedule(shared, info);
        checks.same("key_schedule_context", hex(entry, "key_schedule_context"), schedule.context());
        checks.same("secret", hex(entry, "secret"), schedule.secret());
        checks.same("key", hex(entry, "key"), schedule.key());
        checks.same("base_nonce", hex(entry, "base_nonce"), schedule.baseNonce());
        checks.same("exporter_secret", hex(entry, "exporter_secret"), schedule.exporterSecret());

        JsonArray messages = entry.getAsJsonArray("encryptions");
        for (int i = 0; i < messages.size(); i++) {
            JsonObject message = messages.get(i).getAsJsonObject();
            byte[] nonce = Hpke.nonce(schedule, i);
            byte[] checkData = hex(message, "aad");
            checks.same("nonce " + i, hex(message, "nonce"), nonce);
            checks.same("ct " + i, hex(message, "ct"),
                    Hpke.aesGcm(Cipher.ENCRYPT_MODE, schedule.key(), nonce, checkData, hex(message, "pt")));
            checks.same("pt " + i, hex(message, "pt"),
                    Hpke.aesGcm(Cipher.DECRYPT_MODE, schedule.key(), nonce, checkData, hex(message, "ct")));
        }
        JsonArray exports = entry.getAsJsonArray("exports");
        for (int i = 0; i < exports.size(); i++) {
            JsonObject export = exports.get(i).getAsJsonObject();
            checks.same("export " + i, hex(export, "exported_value"),
                    Hpke.export(schedule, hex(export, "exporter_context"), export.get("L").getAsInt()));
        }

        byte[] text = hex(messages.get(0).getAsJsonObject(), "pt");
        KeysetHandle handle = Hpke.importIntoTink(receiver);
        checks.same("Tink opens a message of the compared steps", text,
                opener(handle).decrypt(Hpke.sealWithFixedSender(sender, receiver.publicKey(), text, info), info));
        byte[] fromTink = handle.getPublicKeysetHandle()
                .getPrimitive(RegistryConfiguration.get(), HybridEncrypt.class)
                .encrypt(text, info);
        byte[] tinkSender = Arrays.copyOf(fromTink, 32);
        Hpke.Schedule tinkSchedule = Hpke.schedule(
                Hpke.sharedSecret(receiver.privateKey(), tinkSender, tinkSender, receiver.publicKey()), info);
        checks.same("The compared steps open a message of Tink", text,
                Hpke.aesGcm(Cipher.DECRYPT_MODE, tinkSchedule.key(), tinkSchedule.baseNonce(), new byte[0],
                        Arrays.copyOfRange(fromTink, 32, fromTink.length)));
    }

    // --- E01-10

    /** Writes V12 and the random codes with the keys that Java makes. The keys open nothing. */
    private static void codes(Path out) throws GeneralSecurityException, IOException {
        List<Row> rows = new ArrayList<>();
        rows.add(row("V12", VAULT, METHOD, V12));
        SecureRandom random = new SecureRandom();
        for (int i = 1; i <= RANDOM_CODES; i++) {
            byte[] secret = new byte[20];
            random.nextBytes(secret);
            String code = VaultCode.write(secret, VaultCode.VAULT_CODE);
            rows.add(row("random " + i, UUID.randomUUID(), UUID.randomUUID(), code));
        }
        Files.writeString(out, new GsonBuilder().setPrettyPrinting().create().toJson(rows));
        System.out.println("V12 and " + RANDOM_CODES + " random codes with their keys");
        System.out.println("V12 unlock key " + rows.get(0).unlockKey());
        System.out.println("V12 public key " + rows.get(0).publicKey());
    }

    private static Row row(String name, UUID vaultId, UUID methodId, String code) throws GeneralSecurityException {
        byte[] secret = VaultCode.read(code, VaultCode.VAULT_CODE);
        byte[] unlockKey = Hpke.unlockKey(secret, vaultId, VaultCode.VAULT_CODE);
        Hpke.Pair pair = Hpke.methodKeyPair(unlockKey, vaultId, methodId);
        return new Row(name, vaultId, methodId, code, HEX.formatHex(unlockKey), HEX.formatHex(pair.publicKey()));
    }

    private static void compare(Path javaFile, List<Path> browserFiles) throws GeneralSecurityException, IOException {
        if (browserFiles.isEmpty()) {
            throw new IllegalArgumentException("No browser result");
        }
        Gson gson = new Gson();
        Row[] rows = gson.fromJson(Files.readString(javaFile), Row[].class);
        if (rows.length != RANDOM_CODES + 1) {
            throw new GeneralSecurityException("Wrong number of codes: " + rows.length);
        }
        for (Path file : browserFiles) {
            BrowserResult result = gson.fromJson(Files.readString(file), BrowserResult.class);
            Map<String, Map<String, Keys>> loads = new LinkedHashMap<>();
            loads.put("first load", result.firstLoad());
            loads.put("after reload", result.afterReload());
            for (Map.Entry<String, Map<String, Keys>> load : loads.entrySet()) {
                int comparisons = 0;
                for (Row row : rows) {
                    Keys keys = load.getValue().get(row.name());
                    if (keys == null) {
                        throw new GeneralSecurityException("MISSING " + result.browser() + ", " + row.name());
                    }
                    String title = result.browser() + ", " + load.getKey() + ", " + row.name();
                    comparisons += Checks.run(title, checks -> compareRow(checks, row, keys)).size();
                }
                System.out.println("same   " + result.browser() + ", " + load.getKey() + ": " + rows.length
                        + " codes, " + comparisons + " comparisons");
            }
        }
        System.out.println("Each comparison also failed with its own planted fault.");
        System.out.println("RESULT E01-10: Java and each browser make the same keys");
    }

    private static void compareRow(Checks checks, Row row, Keys browser) throws GeneralSecurityException {
        byte[] browserUnlockKey = HEX.parseHex(browser.unlockKey());
        byte[] javaPublicKey = HEX.parseHex(row.publicKey());
        checks.same("unlock key", HEX.parseHex(row.unlockKey()), browserUnlockKey);
        checks.same("public key made in the browser", javaPublicKey, HEX.parseHex(browser.publicKey()));
        // This is what the server does: it gets the unlock key of the browser and makes the pair itself.
        Hpke.Pair pair = Hpke.methodKeyPair(browserUnlockKey, row.vaultId(), row.methodId());
        checks.same("public key made by Java from the unlock key of the browser", javaPublicKey, pair.publicKey());
    }

    // --- Helpers

    private static HybridDecrypt opener(KeysetHandle handle) throws GeneralSecurityException {
        return handle.getPrimitive(RegistryConfiguration.get(), HybridDecrypt.class);
    }

    private static byte[] hex(JsonObject object, String name) {
        return HEX.parseHex(object.get(name).getAsString());
    }

    private static byte[] counting(int first, int length) {
        byte[] bytes = new byte[length];
        for (int i = 0; i < length; i++) {
            bytes[i] = (byte) (first + i);
        }
        return bytes;
    }
}
