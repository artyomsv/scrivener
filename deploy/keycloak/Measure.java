import com.google.common.hash.BloomFilter;
import com.google.common.hash.Funnels;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;

/** TRIAL. The filter of Keycloak with our list. "count", or "found" for a password that it refuses. */
public final class Measure {
    private static final SecureRandom RANDOM = new SecureRandom();

    public static void main(String[] words) throws Exception {
        List<String> list = Files.readAllLines(Path.of("/docvault/keycloak/refused-passwords.txt"));
        BloomFilter<String> filter =
                BloomFilter.create(
                        Funnels.stringFunnel(StandardCharsets.UTF_8), (long) list.size(), 1e-4);
        list.forEach(word -> filter.put(word.toLowerCase()));
        if (words[0].equals("count")) {
            long found = 0;
            for (int i = 0; i < 20_000_000; i++) {
                found += filter.mightContain(password()) ? 1 : 0;
            }
            System.out.println("MEASURE 20000000 random passwords, refused by the filter: " + found);
            return;
        }
        String password = password();
        while (!filter.mightContain(password)) {
            password = password();
        }
        System.out.println(password);
    }

    private static String password() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
