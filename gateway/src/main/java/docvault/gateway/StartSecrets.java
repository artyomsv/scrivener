package docvault.gateway;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadFeature;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/**
 * The secret start values (docs/spec/04, section 15.3): the job token, and key and certificate of
 * this unit as a PKCS12 file with its password, and in a unit B also the AI key. It is a class and
 * not a record, because a record shows its values.
 */
final class StartSecrets {

    static final String JOB_TOKEN = "jobToken";
    static final String KEY_STORE = "keyStore";
    static final String KEY_STORE_PASSWORD = "keyStorePassword";
    static final String AI_KEY = "aiKey";
    static final String STANDARD_INPUT = "standard_input";

    private static final Set<String> NAMES = Set.of(JOB_TOKEN, KEY_STORE, KEY_STORE_PASSWORD);
    private static final int MAX_BYTES = 64 * 1024;
    private static final JsonFactory JSON =
            JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();

    /** An AI answer is searched for the key. A very short one would be found in good texts. */
    private static final Pattern AI_KEY_FORM = Pattern.compile("[A-Za-z0-9._~+/=-]{16,4096}");

    private final String jobToken;
    private final Optional<String> aiKey;
    private final SSLContext serverTls;

    private StartSecrets(String jobToken, byte[] keyStore, String password, Optional<String> aiKey)
            throws StartRefusedException {
        // The token goes into a header, so a line break in it would add a header.
        if (!jobToken.matches("[A-Za-z0-9._~+/=-]+")) {
            throw new StartRefusedException(JOB_TOKEN);
        }
        if (aiKey.isPresent() && !AI_KEY_FORM.matcher(aiKey.get()).matches()) {
            throw new StartRefusedException(AI_KEY);
        }
        this.jobToken = jobToken;
        this.aiKey = aiKey;
        this.serverTls = serverTls(keyStore, password.toCharArray());
    }

    /**
     * One JSON object with only texts, up to the end of the input. The PKCS12 file is base64.
     *
     * @param withAi a unit B must get the AI key, and a unit A must not
     */
    static StartSecrets fromText(InputStream input, boolean withAi) throws StartRefusedException {
        Map<String, String> values = new HashMap<>();
        try {
            byte[] text = input.readNBytes(MAX_BYTES + 1);
            if (text.length > MAX_BYTES || !readObject(text, values)) {
                throw new StartRefusedException(STANDARD_INPUT);
            }
        } catch (IOException e) {
            throw new StartRefusedException(STANDARD_INPUT);
        }
        Set<String> names = new HashSet<>(NAMES);
        if (withAi) {
            names.add(AI_KEY);
        }
        if (!values.keySet().equals(names)) {
            throw new StartRefusedException(STANDARD_INPUT);
        }
        byte[] keyStore;
        try {
            keyStore = Base64.getDecoder().decode(values.get(KEY_STORE));
        } catch (IllegalArgumentException e) {
            throw new StartRefusedException(KEY_STORE);
        }
        return new StartSecrets(
                values.get(JOB_TOKEN),
                keyStore,
                values.get(KEY_STORE_PASSWORD),
                Optional.ofNullable(values.get(AI_KEY)));
    }

    /**
     * One file per value, with the same names. The PKCS12 file is not base64.
     *
     * @param aiFolder of the AI key, which lives longer than a unit. Empty in a unit A
     */
    static StartSecrets fromFiles(Path folder, Optional<Path> aiFolder)
            throws StartRefusedException {
        Optional<String> aiKey = Optional.empty();
        if (aiFolder.isPresent()) {
            aiKey = Optional.of(new String(file(aiFolder.get(), AI_KEY), StandardCharsets.UTF_8));
        }
        return new StartSecrets(
                new String(file(folder, JOB_TOKEN), StandardCharsets.UTF_8),
                file(folder, KEY_STORE),
                new String(file(folder, KEY_STORE_PASSWORD), StandardCharsets.UTF_8),
                aiKey);
    }

    /** For the header of the calls to the service. */
    String jobToken() {
        return jobToken;
    }

    /** For the header of the calls to the provider. Empty in a unit A. */
    Optional<String> aiKey() {
        return aiKey;
    }

    SSLContext serverTls() {
        return serverTls;
    }

    @Override
    public String toString() {
        return "StartSecrets[jobToken, serverTls, aiKey]";
    }

    private static byte[] file(Path folder, String name) throws StartRefusedException {
        try (InputStream content = Files.newInputStream(folder.resolve(name))) {
            byte[] bytes = content.readNBytes(MAX_BYTES + 1);
            if (bytes.length <= MAX_BYTES) {
                return bytes;
            }
        } catch (IOException e) {
            // Refused below, as a file that is too large.
        }
        throw new StartRefusedException(name);
    }

    /** False if the text is not exactly one object with only texts in it. */
    private static boolean readObject(byte[] text, Map<String, String> values) throws IOException {
        try (JsonParser json = JSON.createParser(text)) {
            if (json.nextToken() != JsonToken.START_OBJECT) {
                return false;
            }
            while (json.nextToken() == JsonToken.FIELD_NAME) {
                String name = json.currentName();
                if (json.nextToken() != JsonToken.VALUE_STRING) {
                    return false;
                }
                values.put(name, json.getText());
            }
            return json.currentToken() == JsonToken.END_OBJECT && json.nextToken() == null;
        }
    }

    private static SSLContext serverTls(byte[] keyStore, char[] password)
            throws StartRefusedException {
        try {
            KeyStore store = KeyStore.getInstance("PKCS12");
            store.load(new ByteArrayInputStream(keyStore), password);
            if (store.size() != 1 || !store.isKeyEntry(store.aliases().nextElement())) {
                throw new StartRefusedException(KEY_STORE);
            }
            KeyManagerFactory keys =
                    KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keys.init(store, password);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(keys.getKeyManagers(), null, null);
            return context;
        } catch (IOException | GeneralSecurityException e) {
            throw new StartRefusedException(KEY_STORE);
        }
    }
}
