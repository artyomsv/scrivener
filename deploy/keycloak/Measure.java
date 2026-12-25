import com.google.common.hash.BloomFilter;
import com.google.common.hash.Funnels;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;

/** TEMPORARY. The filter of Keycloak 26.7.0, with our list. "count" or "user NAME found|free". */
public final class Measure {
    private static final SecureRandom RANDOM = new SecureRandom();

    public static void main(String[] words) throws Exception {
        List<String> list = Files.readAllLines(Path.of("/docvault/keycloak/refused-passwords.txt"));
        if (words[0].equals("count")) {
            for (double rate : new double[] {1e-4, 1e-12}) {
                BloomFilter<String> filter = filter(list, rate);
                long found = 0;
                for (int i = 0; i < 20_000_000; i++) {
                    found += filter.mightContain(password()) ? 1 : 0;
                }
                System.out.println("rate " + rate + ": 20000000 passwords, found " + found);
            }
            return;
        }
        BloomFilter<String> filter = filter(list, 1e-4);
        String password = password();
        while (filter.mightContain(password) != words[2].equals("found")) {
            password = password();
        }
        System.out.print(
                "{\"username\": \"" + words[1] + "\", \"enabled\": true, \"credentials\": [{\"type\": \"password\", "
                        + "\"value\": \"" + password + "\", \"temporary\": false}]}");
    }

    private static BloomFilter<String> filter(List<String> list, double rate) {
        BloomFilter<String> filter =
                BloomFilter.create(Funnels.stringFunnel(StandardCharsets.UTF_8), (long) list.size(), rate);
        list.forEach(word -> filter.put(word.toLowerCase()));
        return filter;
    }

    private static String password() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
