import com.google.crypto.tink.subtle.X25519;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.KDF;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.HKDFParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** The steps of RFC 9180 for mode 0, KEM 0x0020, KDF 0x0001, AEAD 0x0002. Adapted from spike 1. */
final class Rfc9180 {
    private static final byte[] NONE = {};
    private static final byte[] KEM = {'K', 'E', 'M', 0, 0x20};
    private static final byte[] HPKE = {'H', 'P', 'K', 'E', 0, 0x20, 0, 1, 0, 2};

    private Rfc9180() {}

    static byte[] hkdf(byte[] input, byte[] info) throws GeneralSecurityException {
        return KDF.getInstance("HKDF-SHA256")
                .deriveData(HKDFParameterSpec.ofExtract().addIKM(input).thenExpand(info, 32));
    }

    private static byte[] extract(byte[] suite, byte[] salt, String label, byte[] input)
            throws GeneralSecurityException {
        HKDFParameterSpec.Builder builder = HKDFParameterSpec.ofExtract();
        if (salt.length > 0) {
            builder.addSalt(salt);
        }
        byte[] labeled = concat(ascii("HPKE-v1"), suite, ascii(label), input);
        return KDF.getInstance("HKDF-SHA256").deriveData(builder.addIKM(labeled).extractOnly());
    }

    private static byte[] expand(byte[] suite, byte[] key, String label, byte[] info, int length)
            throws GeneralSecurityException {
        byte[] size = {(byte) (length >> 8), (byte) length};
        byte[] labeled = concat(size, ascii("HPKE-v1"), suite, ascii(label), info);
        SecretKeySpec extracted = new SecretKeySpec(key, "Generic");
        return KDF.getInstance("HKDF-SHA256")
                .deriveData(HKDFParameterSpec.expandOnly(extracted, labeled, length));
    }

    private static byte[] shared(byte[] privateKey, byte[] encapsulated, byte[] receiver)
            throws GeneralSecurityException {
        byte[] agreed = X25519.computeSharedSecret(privateKey, encapsulated);
        byte[] extracted = extract(KEM, NONE, "eae_prk", agreed);
        return expand(KEM, extracted, "shared_secret", concat(encapsulated, receiver), 32);
    }

    private record Schedule(
            byte[] context, byte[] secret, byte[] key, byte[] nonce, byte[] exporter) {}

    private static Schedule schedule(byte[] shared, byte[] info) throws GeneralSecurityException {
        byte[] context =
                concat(
                        new byte[1],
                        extract(HPKE, NONE, "psk_id_hash", NONE),
                        extract(HPKE, NONE, "info_hash", info));
        byte[] secret = extract(HPKE, shared, "secret", NONE);
        return new Schedule(
                context,
                secret,
                expand(HPKE, secret, "key", context, 32),
                expand(HPKE, secret, "base_nonce", context, 12),
                expand(HPKE, secret, "exp", context, 32));
    }

    private static byte[] aesGcm(int mode, byte[] key, byte[] nonce, byte[] checkData, byte[] input)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        cipher.updateAAD(checkData);
        return cipher.doFinal(input);
    }

    /**
     * The messages of the file have check data, and Tink has none for HPKE. So the steps are
     * compared with the file, and Tink then opens a message made with the key and nonce of the
     * file. The Python side makes the same bytes; the hash goes to a file for the comparison.
     */
    static void check(Checks checks, Path file, Path out)
            throws GeneralSecurityException, IOException {
        JsonObject entry = null;
        int found = 0;
        for (JsonElement element :
                JsonParser.parseString(Files.readString(file)).getAsJsonArray()) {
            JsonObject candidate = element.getAsJsonObject();
            if (candidate.get("mode").getAsInt() == 0
                    && candidate.get("kem_id").getAsInt() == 0x20
                    && candidate.get("kdf_id").getAsInt() == 1
                    && candidate.get("aead_id").getAsInt() == 2) {
                entry = candidate;
                found++;
            }
        }
        checks.that("one RFC entry", found == 1);
        int before = checks.passed();
        for (String side : new String[] {"R", "E"}) {
            byte[] extracted = extract(KEM, NONE, "dkp_prk", hex(entry, "ikm" + side));
            byte[] privateKey = expand(KEM, extracted, "sk", NONE, 32);
            checks.same("sk" + side + "m", hex(entry, "sk" + side + "m"), privateKey);
            checks.same(
                    "pk" + side + "m",
                    hex(entry, "pk" + side + "m"),
                    X25519.publicFromPrivate(privateKey));
        }
        byte[] encapsulated = hex(entry, "enc");
        byte[] info = hex(entry, "info");
        Suite1.KeyPair pair = new Suite1.KeyPair(hex(entry, "skRm"), hex(entry, "pkRm"));
        checks.same("enc", hex(entry, "pkEm"), encapsulated);
        byte[] shared = shared(pair.privateKey(), encapsulated, pair.publicKey());
        checks.same("shared_secret", hex(entry, "shared_secret"), shared);
        Schedule steps = schedule(shared, info);
        checks.same("context", hex(entry, "key_schedule_context"), steps.context());
        checks.same("secret", hex(entry, "secret"), steps.secret());
        checks.same("key", hex(entry, "key"), steps.key());
        checks.same("base_nonce", hex(entry, "base_nonce"), steps.nonce());
        checks.same("exporter_secret", hex(entry, "exporter_secret"), steps.exporter());

        JsonArray messages = entry.getAsJsonArray("encryptions");
        for (int i = 0; i < messages.size(); i++) {
            JsonObject message = messages.get(i).getAsJsonObject();
            byte[] nonce = steps.nonce().clone();
            nonce[11] ^= (byte) i;
            nonce[10] ^= (byte) (i >> 8);
            byte[] data = hex(message, "aad");
            byte[] text = hex(message, "pt");
            byte[] locked = hex(message, "ct");
            checks.same("nonce " + i, hex(message, "nonce"), nonce);
            checks.same(
                    "ct " + i, locked, aesGcm(Cipher.ENCRYPT_MODE, steps.key(), nonce, data, text));
            // Tink for AES-GCM takes check data, so it opens the message of the file itself.
            byte[] value = concat(new byte[] {1, 1}, nonce, locked);
            checks.opens(
                    "Tink AES-GCM " + i, text, () -> Suite1.open(steps.key(), value, data));
        }
        JsonArray exports = entry.getAsJsonArray("exports");
        for (int i = 0; i < exports.size(); i++) {
            JsonObject export = exports.get(i).getAsJsonObject();
            byte[] context = hex(export, "exporter_context");
            checks.same(
                    "export " + i,
                    hex(export, "exported_value"),
                    expand(HPKE, steps.exporter(), "sec", context, export.get("L").getAsInt()));
        }

        byte[] text = hex(messages.get(0).getAsJsonObject(), "pt");
        byte[] locked =
                aesGcm(
                        Cipher.ENCRYPT_MODE,
                        hex(entry, "key"),
                        hex(entry, "base_nonce"),
                        NONE,
                        text);
        byte[] fixed = concat(new byte[] {1, 1}, encapsulated, locked);
        checks.opens(
                "Tink HPKE opens with the values of the file",
                text,
                () -> Suite1.unseal(pair, fixed, info));
        checks.refused(
                "Tink HPKE, other info",
                () -> Suite1.unseal(pair, fixed, concat(info, ascii("a"))));
        byte[] sealed = Suite1.seal(pair.publicKey(), text, info);
        byte[] sender = Arrays.copyOfRange(sealed, 2, 34);
        Schedule mine = schedule(shared(pair.privateKey(), sender, pair.publicKey()), info);
        byte[] rest = Arrays.copyOfRange(sealed, 34, sealed.length);
        checks.same(
                "The steps open a message of Tink",
                text,
                aesGcm(Cipher.DECRYPT_MODE, mine.key(), mine.nonce(), NONE, rest));
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(fixed);
        Files.writeString(out, HexFormat.of().formatHex(hash) + "\n");
        System.out.printf(
                "java RFC 9180: %d checks passed, %d messages%n",
                checks.passed() - before, messages.size());
    }

    private static byte[] hex(JsonObject object, String name) {
        return HexFormat.of().parseHex(object.get(name).getAsString());
    }

    static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }
}
